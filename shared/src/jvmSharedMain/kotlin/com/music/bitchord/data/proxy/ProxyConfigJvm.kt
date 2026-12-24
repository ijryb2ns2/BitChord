package com.music.bitchord.data.proxy

import java.net.InetSocketAddress
import java.net.Proxy

/**
 * The endpoint as java.net understands it, kept on the JVM source set because
 * `java.net` does not exist in common code. Resolution is left to connect
 * time, so a proxy hostname that only resolves through a VPN still works.
 */
fun ProxyConfig.toJavaProxy(): Proxy {
    val type = when (protocol) {
        ProxyProtocol.HTTP, ProxyProtocol.HTTPS -> Proxy.Type.HTTP
        ProxyProtocol.SOCKS5 -> Proxy.Type.SOCKS
    }
    return Proxy(type, InetSocketAddress.createUnresolved(host, port))
}
