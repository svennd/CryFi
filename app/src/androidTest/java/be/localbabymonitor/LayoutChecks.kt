package be.localbabymonitor

import android.app.Activity
import android.app.Instrumentation
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Bundle
import android.view.View.MeasureSpec
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import java.io.File

/** Draw only the synthetic preview tree. Never capture the device screen or pairing UI. */
class LayoutChecks : Instrumentation() {
    override fun onCreate(arguments: Bundle?) { super.onCreate(arguments); start() }
    override fun onStart() {
        val result = Bundle()
        try {
            val activity = startActivitySync(Intent(targetContext,MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            var count = 0
            for (sample in Sample.entries) for (large in listOf(false,true)) for (night in listOf(false,true)) {
                val width = if (large) 320 else 360
                lateinit var bitmap: Bitmap
                runOnMainSync {
                    val view = ComposeView(activity)
                    activity.setContentView(view)
                    view.setContent {
                        CompositionLocalProvider(LocalDensity provides Density(1f,if (large) 2f else 1f)) {
                            SampleScreen(sample,night)
                        }
                    }
                    view.measure(MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED))
                    check(view.measuredHeight in 150..6000)
                    view.layout(0,0,width,view.measuredHeight)
                    bitmap = Bitmap.createBitmap(width,view.height,Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(bitmap))
                }
                val name = "layout-${sample.name}-$width-${if (night) "night" else "light"}.png"
                File(targetContext.cacheDir,name).outputStream().use {
                    check(bitmap.compress(Bitmap.CompressFormat.PNG,100,it))
                }
                bitmap.recycle()
                count++
            }
            runOnMainSync { activity.finish() }
            result.putString("stream","Rendered $count previews")
            finish(Activity.RESULT_OK,result)
        } catch (e: Throwable) {
            result.putString("stream",e.stackTraceToString())
            finish(Activity.RESULT_CANCELED,result)
        }
    }
}
