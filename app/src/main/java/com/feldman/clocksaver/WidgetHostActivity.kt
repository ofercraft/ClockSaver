//package com.feldman.clocksaver
//
//import android.appwidget.AppWidgetHost
//import android.appwidget.AppWidgetManager
//import android.appwidget.AppWidgetProviderInfo
//import android.content.Intent
//import android.os.Bundle
//import androidx.activity.ComponentActivity
//import androidx.activity.compose.setContent
//
//class WidgetHostActivity : ComponentActivity() {
//
//    companion object {
//        private const val APPWIDGET_HOST_ID = 1024
//        private const val REQUEST_PICK_APPWIDGET = 1
//        private const val REQUEST_CONFIGURE_APPWIDGET = 2
//    }
//
//    private lateinit var appWidgetManager: AppWidgetManager
//    private lateinit var appWidgetHost: AppWidgetHost
//
//    override fun onCreate(savedInstanceState: Bundle?) {
//        super.onCreate(savedInstanceState)
//
//        appWidgetManager = AppWidgetManager.getInstance(this)
//        appWidgetHost = AppWidgetHost(this, APPWIDGET_HOST_ID)
//        appWidgetHost.startListening()
//
//        setContent {
//            EditPage(
//                activity = this,
//                appWidgetHost = appWidgetHost,
//                appWidgetManager = appWidgetManager
//            )
//        }
//    }
//
//    // 👇 put your onActivityResult right here
//    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
//        super.onActivityResult(requestCode, resultCode, data)
//
//        if (requestCode == REQUEST_PICK_APPWIDGET && resultCode == RESULT_OK) {
//            val appWidgetId = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1) ?: return
//            val appWidgetInfo = appWidgetManager.getAppWidgetInfo(appWidgetId)
//
//            if (appWidgetInfo.configure != null) {
//                // Widget requires configuration
//                val intent = Intent(AppWidgetManager.ACTION_APPWIDGET_CONFIGURE).apply {
//                    component = appWidgetInfo.configure
//                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
//                }
//                startActivityForResult(intent, REQUEST_CONFIGURE_APPWIDGET)
//            } else {
//                // Widget ready to be added
//                addWidgetToLayout(appWidgetId, appWidgetInfo)
//            }
//        }
//    }
//
//    private fun addWidgetToLayout(appWidgetId: Int, appWidgetInfo: AppWidgetProviderInfo) {
//        val hostView = appWidgetHost.createView(this, appWidgetId, appWidgetInfo)
//        hostView.setAppWidget(appWidgetId, appWidgetInfo)
//
//        // TODO: add hostView into your layout (e.g. a FrameLayout in setContentView)
//    }
//
//    override fun onDestroy() {
//        super.onDestroy()
//        appWidgetHost.stopListening()
//    }
//}
