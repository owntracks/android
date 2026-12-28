package org.owntracks.android.ui.preferences.about

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** A library the app is built with, as the About screen lists it. */
data class Library(
    val id: String,
    val name: String,
    val version: String?,
    /** Its licences: SPDX identifiers where they have one, otherwise their names. */
    val licenses: List<String>,
    val website: String?,
)

/**
 * The libraries in the build's AboutLibraries definitions (`res/raw/aboutlibraries.json`), by name.
 */
fun parseLibraries(json: String): List<Library> {
  val definitions = format.decodeFromString<Definitions>(json)
  return definitions.libraries
      .map { library ->
        Library(
            id = library.uniqueId,
            name = library.name?.takeIf { it.isNotBlank() } ?: library.uniqueId,
            version = library.artifactVersion,
            licenses = library.licenses.map { definitions.licenses[it]?.label ?: it },
            website = library.website,
        )
      }
      .sortedBy { it.name.lowercase() }
}

private val format = Json { ignoreUnknownKeys = true }

@Serializable
private data class Definitions(
    val libraries: List<LibraryDefinition> = emptyList(),
    val licenses: Map<String, LicenseDefinition> = emptyMap(),
)

@Serializable
private data class LibraryDefinition(
    val uniqueId: String,
    val name: String? = null,
    val artifactVersion: String? = null,
    val licenses: List<String> = emptyList(),
    val website: String? = null,
)

@Serializable
private data class LicenseDefinition(val name: String, val spdxId: String? = null) {
  /**
   * The short SPDX identifier where there is one: offline, the name is whatever the first POM
   * called it. "ASDKL" is AboutLibraries' own identifier for the Android SDK licence, not SPDX's.
   */
  val label: String
    get() = spdxId?.takeUnless { it == "ASDKL" } ?: name
}
