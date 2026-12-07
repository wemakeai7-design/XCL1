package life.xchange.cli.operations

import life.xchange.cli.CLI
import life.xchange.cli.operations.Executable.Companion.logger
import life.xchange.util.prettyColumns
import org.koin.core.annotation.Factory
import org.koin.core.annotation.Named

fun interface HelpOperation : Executable {
  fun commandMap(): Map<String, String>

  override fun execute(args: List<String>) {
    logger.info("mod-loader ${this::class.simpleName?.lowercase()}")
    logger.info("Commands:")
    commandMap().prettyColumns().forEach { logger.info(it, indent = 1) }
  }
}

@Factory
@Named("help")
fun help() = Operation { args ->
  Operation.dispatch<HelpOperation>(args, CLI::showHelp) {
    logger.err("I don't know more about ${args.first()}")
  }
}