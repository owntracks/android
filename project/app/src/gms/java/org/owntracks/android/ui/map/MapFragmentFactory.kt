package org.owntracks.android.ui.map

import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentFactory
import javax.inject.Inject
import org.owntracks.android.preferences.Preferences
import org.owntracks.android.support.ContactImages
import timber.log.Timber

/**
 * An [FragmentFactory] instance that can either provide a GoogleMap fragment or an OSM fragment
 * depending on whether the use-osm-map preference is set.
 *
 * @property preferences can be used to decide what implementation of [MapFragment] should be used.
 * @property contactImages Renders contacts' pictures
 */
class MapFragmentFactory
@Inject
constructor(
    private val preferences: Preferences,
    private val contactImages: ContactImages,
) : FragmentFactory() {
  override fun instantiate(classLoader: ClassLoader, className: String): Fragment {
    Timber.d("Instantiating Fragment for $className")
    return if (MapFragment::class.java.isAssignableFrom(classLoader.loadClass(className))) {
      preferences.mapLayerStyle
          .getFragmentClass()
          .getConstructor(Preferences::class.java, ContactImages::class.java)
          .newInstance(preferences, contactImages)
    } else {
      super.instantiate(classLoader, className)
    }
  }
}
