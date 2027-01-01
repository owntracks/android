package org.owntracks.android.support

import android.text.format.DateUtils
import java.text.DateFormat
import java.time.Instant

/** [instant] as a time if it's today, otherwise as a date, or empty for no instant. */
fun relativeTimeSpanString(instant: Instant?): String =
    when {
      instant == null || instant == Instant.MIN -> ""
      DateUtils.isToday(instant.toEpochMilli()) ->
          DateFormat.getTimeInstance(DateFormat.SHORT).format(instant.toEpochMilli())
      else -> DateFormat.getDateInstance(DateFormat.SHORT).format(instant.toEpochMilli())
    }
