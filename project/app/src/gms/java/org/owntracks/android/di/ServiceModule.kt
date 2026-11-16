package org.owntracks.android.di

import android.app.Service
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.components.ServiceComponent
import dagger.hilt.android.scopes.ServiceScoped
import org.owntracks.android.gms.location.activity.GMSMotionActivityClient
import org.owntracks.android.gms.location.geofencing.GMSGeofencingClient
import org.owntracks.android.location.activity.MotionActivityClient
import org.owntracks.android.location.geofencing.GeofencingClient

@InstallIn(ServiceComponent::class)
@Module
class ServiceModule {
  @Provides
  @ServiceScoped
  fun getGeofencingClient(service: Service): GeofencingClient = GMSGeofencingClient.create(service)

  @Provides
  @ServiceScoped
  fun getMotionActivityClient(service: Service): MotionActivityClient =
      GMSMotionActivityClient.create(service)
}
