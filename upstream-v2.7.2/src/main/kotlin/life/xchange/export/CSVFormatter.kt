package life.xchange.export

import life.xchange.carefully
import life.xchange.ui.ColumnDefinition
import org.apache.commons.csv.CSVFormat
import org.apache.commons.csv.CSVPrinter
import java.io.BufferedWriter

class CSVFormatter<T>(override val columns: List<ColumnDefinition<T, *>>) : Formatter<T> {
  private val csvFormat = CSVFormat.DEFAULT.builder()
    .setHeader(*columns.map { it.name }.toTypedArray())
    .get()

  override fun BufferedWriter.writeItems(items: Iterable<T>) {
    CSVPrinter(this, csvFormat).use { printer ->
      items.forEach { item ->
        carefully {
          printer.printRecord(*columns.map { it.property(item) }.toTypedArray())
        }
      }
    }
  }
}