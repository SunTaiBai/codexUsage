package io.github.yunhyok.usagering.data

import android.content.Context

// Updated from Usage Ring. Credentials never cross this API.
internal object NativeCodexBridgeNative {
    init { System.loadLibrary("usage_ring_codex") }
    external fun start(context: Context, request: String, loader:ClassLoader,
                       word0:Long, word1:Long, word2:Long, word3:Long): String
    external fun beginDeviceLogin(request: String): String
    external fun pollLogin(request: String): String
    external fun readRateLimits(request: String): String
    external fun readUsage(request: String): String
    external fun readModels(request: String): String
    external fun logout(request: String): String
    external fun shutdown(request: String): String
}
