package org.owntracks.android.location.activity

/**
 * What the device's user is doing, as published in a location message's `motionactivities` field.
 * The values are the ones OwnTracks iOS sends (CoreMotion's activity names), so every OwnTracks
 * client can read them the same way.
 */
enum class MotionActivity(val value: String) {
  AUTOMOTIVE("automotive"), // Any vehicle: car, bus or train
  CYCLING("cycling"),
  RUNNING("running"),
  WALKING("walking"),
  STATIONARY("stationary"),
}

/** Keeps [org.owntracks.android.data.repos.MotionActivityRepo] fed with the current activity. */
interface MotionActivityClient {
  fun start()

  fun stop()
}
