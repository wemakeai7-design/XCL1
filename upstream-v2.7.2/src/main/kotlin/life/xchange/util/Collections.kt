package life.xchange.util

fun <K, V> Map<K, Iterable<V>>.flatten(): List<Pair<K, V>> {
  return flatMap { (k, v) -> v.map { k to it } }
}