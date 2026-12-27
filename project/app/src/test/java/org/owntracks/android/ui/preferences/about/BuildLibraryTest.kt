package org.owntracks.android.ui.preferences.about

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BuildLibraryTest {
  @Test
  fun `a group, name and version line is a library`() {
    assertEquals(
        BuildLibrary("com.squareup.okhttp3", "okhttp", "5.5.1"),
        BuildLibrary.parse("com.squareup.okhttp3:okhttp:5.5.1\n"),
    )
  }

  @Test
  fun `anything else isn't`() {
    assertNull(BuildLibrary.parse(""))
    assertNull(BuildLibrary.parse("com.squareup.okhttp3:okhttp"))
    assertNull(BuildLibrary.parse("a:b:c:d"))
  }
}
