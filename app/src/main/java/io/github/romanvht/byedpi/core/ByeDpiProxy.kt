package io.github.romanvht.byedpi.core

class ByeDpiProxy {
    companion object {
        init {
            System.loadLibrary("byedpi")
        }

        @Volatile
        @JvmStatic
        var protectHandler: ((Int) -> Boolean)? = null

        // Called from native code for every outbound socket. Without a VPN
        // (proxy mode) there is nothing to protect, so allow the socket.
        @JvmStatic
        fun protectFd(fd: Int): Boolean = protectHandler?.invoke(fd) ?: true
    }

    fun startProxy(args: Array<String>): Int = jniStartProxy(args)

    fun stopProxy(): Int {
        return jniStopProxy()
    }

    private external fun jniStartProxy(args: Array<String>): Int
    private external fun jniStopProxy(): Int
}
