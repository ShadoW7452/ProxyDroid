package com.proxydroid.proxy

import android.util.Log
import com.proxydroid.scanner.SqliScanner
import com.proxydroid.state.StateOrchestrator
import io.netty.bootstrap.Bootstrap
import io.netty.bootstrap.ServerBootstrap
import io.netty.buffer.ByteBuf
import io.netty.buffer.Unpooled
import io.netty.channel.Channel
import io.netty.channel.ChannelFuture
import io.netty.channel.ChannelFutureListener
import io.netty.channel.ChannelHandlerContext
import io.netty.channel.ChannelInboundHandlerAdapter
import io.netty.channel.ChannelInitializer
import io.netty.channel.ChannelOption
import io.netty.channel.EventLoopGroup
import io.netty.channel.SimpleChannelInboundHandler
import io.netty.channel.nio.NioEventLoopGroup
import io.netty.channel.socket.SocketChannel
import io.netty.channel.socket.nio.NioServerSocketChannel
import io.netty.channel.socket.nio.NioSocketChannel
import io.netty.handler.codec.http.DefaultFullHttpResponse
import io.netty.handler.codec.http.FullHttpRequest
import io.netty.handler.codec.http.HttpHeaderNames
import io.netty.handler.codec.http.HttpMethod
import io.netty.handler.codec.http.HttpObjectAggregator
import io.netty.handler.codec.http.HttpRequestDecoder
import io.netty.handler.codec.http.HttpResponseEncoder
import io.netty.handler.codec.http.HttpResponseStatus
import io.netty.handler.codec.http.HttpVersion
import io.netty.handler.ssl.SslContextBuilder
import io.netty.handler.ssl.SslHandler
import io.netty.handler.ssl.util.InsecureTrustManagerFactory
import io.netty.util.ReferenceCountUtil
import java.net.InetSocketAddress
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

// ─────────────────────────────────────────────────────────────────────────────
//  ProxyEngine — Netty explicit HTTP/HTTPS MITM proxy.
//
//  AUDIT FIXES v2:
//  [CRITICAL-01] Shared NioEventLoopGroup — zero per-request group creation.
//  [CRITICAL-02] Self-ref captured before lambda; 'this' scope bug eliminated.
//  [CRITICAL-03] Pipeline removal by CLASS reference, not fragile string name.
//  [CRITICAL-04] activeConnections tracked via channel.closeFuture().
//  [HIGH-05]     Non-ByteBuf messages released via ReferenceCountUtil.
//  [HIGH-06]     incrementSqliAlert() removed from MitmHttpHandler (handled in addTrafficEntry).
//  [HIGH-07]     isHttps passed correctly to UpstreamRelayHandler.
//  [LOW-13/14]   Dead ATTR_* fields and unused import removed.
// ─────────────────────────────────────────────────────────────────────────────

class ProxyEngine(
    private val ca: CertificateAuthority,
    private val listenPort: Int = 8080
) {
    companion object {
        private const val TAG                     = "ProxyEngine"
        private const val MAX_CONTENT_LENGTH      = 10 * 1024 * 1024
        private const val SSL_HANDSHAKE_TIMEOUT_MS = 15_000L
    }

    private var bossGroup: EventLoopGroup?     = null
    private var workerGroup: EventLoopGroup?   = null
    private var upstreamGroup: EventLoopGroup? = null   // [FIX CRITICAL-01]
    private var serverChannel: Channel?        = null
    private val activeConnections              = AtomicInteger(0)

    fun start() {
        bossGroup     = NioEventLoopGroup(1)
        workerGroup   = NioEventLoopGroup(4)
        upstreamGroup = NioEventLoopGroup(4)             // [FIX CRITICAL-01]

        // Capture non-null reference before lambda — eliminates !! force-unwrap
        val upstream = upstreamGroup ?: error("upstreamGroup initialisation failed")

        val b = ServerBootstrap()
        b.group(bossGroup, workerGroup)
            .channel(NioServerSocketChannel::class.java)
            .option(ChannelOption.SO_BACKLOG, 256)
            .option(ChannelOption.SO_REUSEADDR, true)
            .childOption(ChannelOption.SO_KEEPALIVE, true)
            .childOption(ChannelOption.TCP_NODELAY, true)
            .childHandler(object : ChannelInitializer<SocketChannel>() {
                override fun initChannel(ch: SocketChannel) {
                    activeConnections.incrementAndGet()
                    StateOrchestrator.setActiveConnections(activeConnections.get())

                    // [FIX CRITICAL-04] Decrement on channel close, not on handler removal.
                    // ProxyFrontendHandler removes itself from the pipeline during CONNECT
                    // handling, so its channelInactive would never fire for HTTPS flows.
                    ch.closeFuture().addListener {
                        activeConnections.decrementAndGet()
                        StateOrchestrator.setActiveConnections(activeConnections.get())
                    }

                    ch.pipeline().addLast(
                        HttpRequestDecoder(),
                        HttpObjectAggregator(MAX_CONTENT_LENGTH),
                        HttpResponseEncoder(),
                        ProxyFrontendHandler(ca, upstream, SSL_HANDSHAKE_TIMEOUT_MS)
                    )
                }
            })

        val f = b.bind(listenPort).sync()
        serverChannel = f.channel()
        Log.i(TAG, "ProxyEngine started on port $listenPort")
        StateOrchestrator.setRunning(true, listenPort)
    }

    fun stop() {
        serverChannel?.close()?.sync()
        // [FIX LOW-15-adjacent] Await shutdown with timeout — no dangling threads
        bossGroup?.shutdownGracefully(0, 5, TimeUnit.SECONDS)?.sync()
        workerGroup?.shutdownGracefully(0, 5, TimeUnit.SECONDS)?.sync()
        upstreamGroup?.shutdownGracefully(0, 5, TimeUnit.SECONDS)?.sync()
        bossGroup     = null
        workerGroup   = null
        upstreamGroup = null
        serverChannel = null
        StateOrchestrator.setRunning(false)
        Log.i(TAG, "ProxyEngine stopped cleanly")
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  ProxyFrontendHandler
// ─────────────────────────────────────────────────────────────────────────────

class ProxyFrontendHandler(
    private val ca: CertificateAuthority,
    private val upstreamGroup: EventLoopGroup,
    private val sslHandshakeTimeoutMs: Long
) : SimpleChannelInboundHandler<FullHttpRequest>() {

    companion object {
        private const val TAG = "ProxyFrontend"
    }

    override fun channelRead0(ctx: ChannelHandlerContext, request: FullHttpRequest) {
        StateOrchestrator.incrementRequest()
        if (request.method() == HttpMethod.CONNECT) {
            handleConnect(ctx, request)
        } else {
            handlePlainHttp(ctx, request)
        }
    }

    private fun handleConnect(ctx: ChannelHandlerContext, request: FullHttpRequest) {
        val parts = request.uri().split(":")
        val host  = parts[0]
        val port  = if (parts.size > 1) parts[1].toIntOrNull() ?: 443 else 443

        Log.d(TAG, "CONNECT $host:$port")

        // [FIX CRITICAL-02] Capture self BEFORE entering the ChannelFutureListener lambda.
        // Inside the lambda, 'this' resolves to ChannelFutureListener — not this handler.
        val selfRef = this

        val established = DefaultFullHttpResponse(
            HttpVersion.HTTP_1_1,
            HttpResponseStatus.valueOf(200, "Connection Established")
        )

        ctx.writeAndFlush(established).addListener(ChannelFutureListener { f ->
            if (!f.isSuccess) { ctx.close(); return@ChannelFutureListener }

            val pipeline = ctx.pipeline()

            // [FIX CRITICAL-03] Remove handlers by CLASS, not by auto-generated name.
            // Netty names handlers as "ClassName#0" when added without explicit name.
            // String-based removal throws NoSuchElementException at runtime.
            pipeline.remove(HttpRequestDecoder::class.java)
            pipeline.remove(HttpObjectAggregator::class.java)
            pipeline.remove(HttpResponseEncoder::class.java)

            val sslCtx    = ca.buildSslContextForHost(host)
            val engine    = sslCtx.createSSLEngine().apply { useClientMode = false }
            val sslHandler = SslHandler(engine).apply {
                handshakeTimeoutMillis = sslHandshakeTimeoutMs
            }
            pipeline.addFirst("ssl", sslHandler)

            pipeline.addLast("dec2",  HttpRequestDecoder())
            pipeline.addLast("agg2",  HttpObjectAggregator(10 * 1024 * 1024))
            pipeline.addLast("enc2",  HttpResponseEncoder())
            pipeline.addLast("mitm",  MitmHttpHandler(ca, host, port, true, upstreamGroup))

            // [FIX CRITICAL-02] Use captured reference — avoids 'this' scope mistake
            pipeline.remove(selfRef)
        })
    }

    private fun handlePlainHttp(ctx: ChannelHandlerContext, request: FullHttpRequest) {
        val uri  = request.uri()
        val host = request.headers().get(HttpHeaderNames.HOST)
            ?: parseHostFromUri(uri)
            ?: run { ctx.close(); return }

        val pipeline = ctx.pipeline()
        pipeline.addLast("mitm", MitmHttpHandler(ca, host, 80, false, upstreamGroup))
        pipeline.remove(this)  // Safe: 'this' is correct here (not inside a lambda)
        ctx.fireChannelRead(request.retain())
    }

    private fun parseHostFromUri(uri: String): String? = try {
        java.net.URL(uri).host
    } catch (_: Exception) { null }

    override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
        Log.w(TAG, "Frontend: ${cause.message}")
        ctx.close()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  MitmHttpHandler
// ─────────────────────────────────────────────────────────────────────────────

class MitmHttpHandler(
    private val ca: CertificateAuthority,
    private val targetHost: String,
    private val targetPort: Int,
    private val isHttps: Boolean,
    private val upstreamGroup: EventLoopGroup    // [FIX CRITICAL-01]
) : SimpleChannelInboundHandler<FullHttpRequest>() {

    companion object {
        private const val TAG = "MitmHttpHandler"
    }

    override fun channelRead0(ctx: ChannelHandlerContext, request: FullHttpRequest) {
        val startMs = System.currentTimeMillis()
        val method  = request.method().name()
        val path    = request.uri()
        val body    = request.content()
            .toString(Charset.forName("UTF-8"))
            .takeIf { it.isNotBlank() }

        val fullUrl     = if (isHttps) "https://$targetHost$path" else "http://$targetHost$path"
        val scanResult  = SqliScanner.scan(fullUrl, body)

        // [FIX HIGH-06] Do NOT call incrementSqliAlert() here.
        // StateOrchestrator.addTrafficEntry() will call it — prevents double-count.
        if (scanResult.detected) Log.w(TAG, "⚠ SQLi [${scanResult.matchedPattern}] $fullUrl")
        StateOrchestrator.incrementIntercepted()

        val rawReq = buildRawRequest(request, targetHost)
        forwardUpstream(rawReq, method, path, startMs, scanResult, ctx)
    }

    private fun forwardUpstream(
        rawReq: ByteBuf,
        method: String,
        path: String,
        startMs: Long,
        scanResult: com.proxydroid.scanner.ScanResult,
        ctx: ChannelHandlerContext
    ) {
        try {
            val upstreamSslCtx = if (isHttps) {
                SslContextBuilder.forClient()
                    .trustManager(InsecureTrustManagerFactory.INSTANCE)
                    .build()
            } else null

            Bootstrap()
                .group(upstreamGroup)          // [FIX CRITICAL-01] shared group
                .channel(NioSocketChannel::class.java)
                .option(ChannelOption.TCP_NODELAY, true)
                .option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 10_000)
                .handler(object : ChannelInitializer<SocketChannel>() {
                    override fun initChannel(ch: SocketChannel) {
                        if (upstreamSslCtx != null) {
                            ch.pipeline().addFirst(
                                upstreamSslCtx.newHandler(ch.alloc(), targetHost, targetPort)
                            )
                        }
                        ch.pipeline().addLast(UpstreamRelayHandler(
                            clientChannel = ctx.channel(),
                            startMs       = startMs,
                            method        = method,
                            host          = targetHost,
                            path          = path,
                            isHttps       = isHttps,       // [FIX HIGH-07]
                            scanResult    = scanResult
                        ))
                    }
                })
                .connect(InetSocketAddress(targetHost, targetPort))
                .addListener { f ->
                    if (f.isSuccess) {
                        (f as ChannelFuture).channel().writeAndFlush(rawReq)
                    } else {
                        ReferenceCountUtil.release(rawReq)
                        Log.w(TAG, "Upstream failed: $targetHost — ${f.cause()?.message}")
                        sendGatewayError(ctx)
                    }
                }
        } catch (e: Exception) {
            ReferenceCountUtil.release(rawReq)
            Log.e(TAG, "Forward error: ${e.message}", e)
            sendGatewayError(ctx)
        }
    }

    private fun buildRawRequest(req: FullHttpRequest, host: String): ByteBuf {
        val sb = StringBuilder()
        sb.append("${req.method().name()} ${req.uri()} HTTP/1.1\r\n")
        sb.append("Host: $host\r\n")
        req.headers().forEach { (k, v) ->
            if (!k.equals("Host", ignoreCase = true) &&
                !k.equals("Proxy-Connection", ignoreCase = true) &&
                !k.equals("Proxy-Authorization", ignoreCase = true)) {
                sb.append("$k: $v\r\n")
            }
        }
        sb.append("Connection: close\r\n\r\n")
        val headerBytes = sb.toString().toByteArray(Charsets.UTF_8)
        // copy() is independent of the aggregated buffer; autoRelease won't affect it
        val bodySnapshot = req.content().copy()
        val buf = Unpooled.buffer(headerBytes.size + bodySnapshot.readableBytes())
        buf.writeBytes(headerBytes)
        buf.writeBytes(bodySnapshot)
        bodySnapshot.release()
        return buf
    }

    private fun sendGatewayError(ctx: ChannelHandlerContext) {
        if (!ctx.channel().isActive) return
        val resp = DefaultFullHttpResponse(
            HttpVersion.HTTP_1_1,
            HttpResponseStatus.BAD_GATEWAY,
            Unpooled.copiedBuffer("502 Bad Gateway\r\n".toByteArray())
        )
        resp.headers().set(HttpHeaderNames.CONTENT_LENGTH, resp.content().readableBytes())
        ctx.writeAndFlush(resp).addListener(ChannelFutureListener.CLOSE)
    }

    override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
        Log.w(TAG, "MITM: ${cause.message}")
        ctx.close()
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  UpstreamRelayHandler
// ─────────────────────────────────────────────────────────────────────────────

class UpstreamRelayHandler(
    private val clientChannel: Channel,
    private val startMs: Long,
    private val method: String,
    private val host: String,
    private val path: String,
    private val isHttps: Boolean,               // [FIX HIGH-07] no longer hardcoded
    private val scanResult: com.proxydroid.scanner.ScanResult
) : ChannelInboundHandlerAdapter() {

    companion object {
        private const val TAG = "UpstreamRelay"
    }

    private var loggedFirstChunk = false

    override fun channelRead(ctx: ChannelHandlerContext, msg: Any) {
        if (msg is ByteBuf) {
            val bytes = msg.readableBytes().toLong()
            StateOrchestrator.addBytes(bytes)

            // Log traffic entry only on first chunk (contains HTTP status line)
            if (!loggedFirstChunk) {
                loggedFirstChunk = true
                val preview    = msg.toString(0, minOf(msg.readableBytes(), 16), Charsets.UTF_8)
                val statusCode = parseStatusCode(preview)
                val entry = StateOrchestrator.buildEntry(
                    method        = method,
                    host          = host,
                    path          = path,
                    statusCode    = statusCode,
                    responseSize  = bytes,
                    durationMs    = System.currentTimeMillis() - startMs,
                    isHttps       = isHttps,   // [FIX HIGH-07]
                    sqliDetected  = scanResult.detected,
                    alertSeverity = scanResult.severity,
                    alertDetail   = scanResult.detail
                )
                // [FIX HIGH-06] addTrafficEntry handles incrementSqliAlert internally
                StateOrchestrator.addTrafficEntry(entry)
            }

            if (clientChannel.isActive) {
                clientChannel.writeAndFlush(msg.retain())
            } else {
                ReferenceCountUtil.release(msg)  // [FIX HIGH-05] explicit release
            }
        } else {
            // [FIX HIGH-05] Non-ByteBuf (e.g. LastHttpContent) — must release to
            // prevent Netty native memory leak via reference counting.
            ReferenceCountUtil.release(msg)
        }
    }

    private fun parseStatusCode(preview: String): Int = try {
        preview.split(" ").getOrNull(1)?.trim()?.toIntOrNull() ?: 0
    } catch (_: Exception) { 0 }

    override fun channelInactive(ctx: ChannelHandlerContext) {
        if (clientChannel.isActive) {
            clientChannel.writeAndFlush(Unpooled.EMPTY_BUFFER)
                .addListener(ChannelFutureListener.CLOSE)
        }
    }

    override fun exceptionCaught(ctx: ChannelHandlerContext, cause: Throwable) {
        Log.w(TAG, "Relay: ${cause.message}")
        ctx.close()
        if (clientChannel.isActive) clientChannel.close()
    }
}
