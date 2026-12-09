package com.arzip.app

import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.android.material.button.MaterialButton
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityLaunchTest {

    @Test
    fun mainActivityOpensAndBuildsTheArchiveScreen() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                assertFalse("MainActivity unexpectedly finished", activity.isFinishing)

                val content = activity.findViewById<ViewGroup>(android.R.id.content)
                assertEquals("Main screen was not attached", 1, content.childCount)

                val addFiles = activity.findViewById<MaterialButton>(R.id.add_files_button)
                val addFolder = activity.findViewById<MaterialButton>(R.id.add_folder_button)
                val createZip = activity.findViewById<MaterialButton>(R.id.create_zip_button)
                val extractZip = activity.findViewById<MaterialButton>(R.id.extract_zip_button)
                val status = activity.findViewById<TextView>(R.id.status_message)

                assertNotNull("Add files action is missing", addFiles)
                assertNotNull("Add folder action is missing", addFolder)
                assertNotNull("Create ZIP action is missing", createZip)
                assertNotNull("Extract ZIP action is missing", extractZip)
                assertNotNull("Status area is missing", status)

                assertTrue("Add files action should be enabled", addFiles.isEnabled)
                assertTrue("Add folder action should be enabled", addFolder.isEnabled)
                assertTrue("Create ZIP action should be enabled", createZip.isEnabled)
                assertTrue("Extract ZIP action should be enabled", extractZip.isEnabled)
            }
        }
    }
}
