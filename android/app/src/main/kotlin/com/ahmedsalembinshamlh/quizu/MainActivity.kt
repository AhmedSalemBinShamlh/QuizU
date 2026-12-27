package com.ahmedsalembinshamlh.quizu

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import io.owner.licensing.LicenseAccess

class MainActivity: FlutterActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private val verify = object : Runnable {
        override fun run() {
            if (!active) return
            if (!LicenseAccess.valid(this@MainActivity)) LicenseAccess.lock(this@MainActivity)
            else handler.postDelayed(this, 5000)
        }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!LicenseAccess.valid(this)) LicenseAccess.lock(this)
    }
    override fun configureFlutterEngine(engine: FlutterEngine) {
        super.configureFlutterEngine(engine)
        MethodChannel(engine.dartExecutor.binaryMessenger, "io.owner.licensing/v2")
            .setMethodCallHandler { call, result ->
                if (call.method == "valid") result.success(LicenseAccess.valid(this))
                else result.notImplemented()
            }
    }
    override fun onResume() {
        super.onResume()
        active = true
        verify.run()
    }
    override fun onPause() {
        active = false
        handler.removeCallbacks(verify)
        super.onPause()
    }
    override fun onDestroy() {
        active = false
        handler.removeCallbacks(verify)
        super.onDestroy()
    }
}
