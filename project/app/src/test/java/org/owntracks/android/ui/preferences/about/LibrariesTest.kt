package org.owntracks.android.ui.preferences.about

import org.junit.Assert.assertEquals
import org.junit.Test

class LibrariesTest {
  private val json =
      """
      {
        "libraries": [
          {
            "uniqueId": "com.squareup.okhttp3:okhttp",
            "artifactVersion": "5.5.1",
            "name": "okhttp",
            "website": "https://square.github.io/okhttp/",
            "licenses": ["Apache-2.0"]
          },
          {
            "uniqueId": "org.bouncycastle:bcprov-jdk18on",
            "artifactVersion": "1.87",
            "name": "Bouncy Castle Provider",
            "licenses": ["73252b46f36df25ef51a7994de439aea", "MIT"],
            "somethingNew": true
          },
          { "uniqueId": "com.example:unnamed", "licenses": ["Unlisted"] },
          { "uniqueId": "com.google:sdk", "name": "SDK", "licenses": ["ASDKL"] }
        ],
        "licenses": {
          "Apache-2.0": { "name": "The Apache Software License, Version 2.0", "spdxId": "Apache-2.0" },
          "MIT": { "name": "MIT License", "spdxId": "MIT" },
          "ASDKL": { "name": "Android Software Development Kit License", "spdxId": "ASDKL" },
          "73252b46f36df25ef51a7994de439aea": { "name": "Bouncy Castle Licence" }
        }
      }
      """

  @Test
  fun `libraries are listed by name, with their licences' SPDX identifiers or names`() {
    assertEquals(
        listOf(
            Library(
                "org.bouncycastle:bcprov-jdk18on",
                "Bouncy Castle Provider",
                "1.87",
                listOf("Bouncy Castle Licence", "MIT"),
                null,
            ),
            Library("com.example:unnamed", "com.example:unnamed", null, listOf("Unlisted"), null),
            Library(
                "com.squareup.okhttp3:okhttp",
                "okhttp",
                "5.5.1",
                listOf("Apache-2.0"),
                "https://square.github.io/okhttp/",
            ),
            Library(
                "com.google:sdk",
                "SDK",
                null,
                listOf("Android Software Development Kit License"),
                null,
            ),
        ),
        parseLibraries(json),
    )
  }
}
