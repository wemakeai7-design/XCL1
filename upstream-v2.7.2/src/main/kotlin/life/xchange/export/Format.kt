package life.xchange.export

import life.xchange.ui.ColumnDefinition

enum class Format {
  CSV, JSON;

  fun <T> create(columns: List<ColumnDefinition<T, *>>) = when (this) {
    CSV -> CSVFormatter(columns)
    JSON -> JSONFormatter(columns)
  }
}