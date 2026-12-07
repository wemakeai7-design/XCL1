package life.xchange.cli.operations

import life.xchange.logging.PrintLnLogger
import life.xchange.util.helpfulStackTrace
import org.koin.core.component.KoinComponent
import org.koin.core.component.get
import org.koin.core.component.inject
import org.koin.core.qualifier.named

fun interface Executable {
  fun execute(args: List<String>)

  companion object : KoinComponent {
    val logger: PrintLnLogger by inject()
  }
}

fun interface Operation : Executable {
  companion object : KoinComponent {
    val descriptions = mapOf(
      ::load to "load the enabled mod(s)",
      ::serve to "serve the modded game",
      ::query to "query the list of added mods",
      ::textui to "show the text ui",
      ::add to "<file file...> mod file(s) to add",
      ::remove to "<modName modName...> mod name(s) to remove",
      ::enable to "<modName modName...> mod name(s) to enable",
      ::disable to "<modName modName...> mod name(s) to disable",
      ::info to "<modName modName...> mod name(s) to view information about, empty for base game",
      ::compare to "<file file> two html files to compare",
      ::setting to "show or manage settings",
      ::profile to "show or manage profiles",
      ::recover to "recover deleted or corrupted database file from .unpacked",
      ::refresh to "refresh database information for all mods",
      ::help to "<command> show additional help for a command, if available",
    ).mapKeys { it.key.name }

    fun dispatch(args: List<String>, argsEmptyBlock: () -> Unit) = dispatch<Operation>(args, argsEmptyBlock) {
      get<Operation>(named("help")).execute(args.drop(1))
    }

    inline fun <reified T : Executable> dispatch(args: List<String>, argsEmptyBlock: () -> Unit, noMatchBlock: () -> Unit) {
      val operation = getKoin().getOrNull<T>(named(args.firstOrNull()?.lowercase() ?: ""))
      if (operation != null) {
        try {
          operation.execute(args.drop(1))
        } catch (e: Throwable) {
          println(e.helpfulStackTrace())
        }
      } else if (args.isNotEmpty()) {
        noMatchBlock()
      } else {
        argsEmptyBlock()
      }
    }
  }
}
