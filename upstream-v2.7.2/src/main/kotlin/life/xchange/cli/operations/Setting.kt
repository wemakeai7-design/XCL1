package life.xchange.cli.operations

import life.xchange.cli.operations.Executable.Companion.logger
import life.xchange.settings.Settings
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Named
import kotlin.reflect.KMutableProperty1
import kotlin.reflect.full.memberProperties

@Factory
@Named("setting")
fun setting() = Operation { args ->
  if (args.isEmpty()) {
    Settings::class.memberProperties.filterIsInstance<KMutableProperty1<Settings, *>>().forEach { property ->
      logger.info("${property.name} = ${property.get(Settings)}")
    }
  } else {
    args.forEach { arg ->
      when {
        arg.contains("=") -> {
          val (name, value) = arg.split("=".toRegex(), 2).map(String::trim)
          Settings::class.memberProperties.filterIsInstance<KMutableProperty1<Settings, Any>>().firstOrNull { it.name == name }?.let {
            val v: Any = when (it.returnType.classifier) {
              Boolean::class -> value.toBoolean()
              Int::class -> value.toInt()
              List::class -> value.split(",").map(String::trim)
              else -> value
            }
            it.set(Settings, v)
            logger.info("${it.name} = ${it.get(Settings)}")
          }
        }
        else -> Settings::class.memberProperties.firstOrNull { it.name == arg }?.let {
          logger.info("${it.name} = ${it.get(Settings)}")
        }
      }
    }
  }
}

@Factory
@Named("setting")
fun settingHelp() = HelpOperation {
  mapOf(
    "<blank>" to "query all settings",
    "<setting setting...>" to "query the named setting(s)",
    "<setting=value setting=value...>" to "set the named setting(s)",
  )
}
