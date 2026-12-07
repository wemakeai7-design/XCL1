package life.xchange.export

import life.xchange.ui.ColumnDefinition
import java.io.BufferedWriter
import java.io.OutputStream

sealed interface Formatter<T> {
  val columns: List<ColumnDefinition<T, *>>

  fun BufferedWriter.writeItems(items: Iterable<T>)

  fun writeToStream(out: OutputStream, list: Iterable<T>) {
    out.bufferedWriter().use { writer ->
      writer.writeItems(list)
    }
  }
}