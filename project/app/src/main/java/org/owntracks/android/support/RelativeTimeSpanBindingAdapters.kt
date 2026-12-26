package org.owntracks.android.support

import android.text.format.DateUtils
import android.widget.TextView
import androidx.databinding.BindingAdapter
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

/** Shows [instant] as a time if it's today, otherwise as a date. Shows nothing for no instant. */
@BindingAdapter("relativeTimeSpanString")
fun TextView.setRelativeTimeSpanString(instant: Instant?) {
  text = relativeTimeSpanString(instant)
}

@BindingAdapter("relativeTimeSpanString")
fun TextView.setRelativeTimeSpanString(epochSeconds: Long?) {
  setRelativeTimeSpanString(epochSeconds?.let(Instant::ofEpochSecond))
}
