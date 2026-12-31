package java.net

class InetSocketAddress(val host: String, val port: Int) { constructor(port: Int) : this("127.0.0.1", port) }