package tj.repro.schetchik

import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Модель груза запускается на Android и отвечает рамками. Точность проверяется отдельно, на фото. */
@RunWith(AndroidJUnit4::class)
class CargoTest {
    @Test fun runsOnPhone() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("В сборке нет модели", CargoModel.exists(context))
        val frame = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(120, 90, 60)) }
        repeat(2) {
            CargoModel(context).use { m ->
                repeat(3) {
                    val t = SystemClock.elapsedRealtime()
                    val found = m.find(frame, 0f)
                    Log.i("RESULT", "cargo boxes=${found.size} ms=${SystemClock.elapsedRealtime() - t}")
                    assertTrue(found.isNotEmpty() && found.all { it.second.right <= 1f && it.second.left >= 0f })
                }
            }
        }
    }
}
