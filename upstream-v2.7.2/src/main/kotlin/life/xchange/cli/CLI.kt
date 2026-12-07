package life.xchange.cli

import life.xchange.cli.operations.Operation
import life.xchange.util.prettyColumns
import org.apache.commons.cli.*
import java.nio.file.Path
import java.text.ParseException
import kotlin.system.exitProcess

object CLI {
  val html: Option = Option.builder("f")
    .longOpt("file")
    .hasArg()
    .argName("file")
    .desc("game HTML file to mod")
    .type(Path::class.java)
    .build()
  val debug: Option = Option.builder("d")
    .longOpt("debug")
    .desc("debug database errors to console instead of file")
    .build()
  val root: Option = Option.builder("r")
    .longOpt("root")
    .hasArg()
    .argName("dir")
    .desc("root directory for the game")
    .type(Path::class.java)
    .build()
  val quiet: Option = Option.builder("q")
    .longOpt("quiet")
    .desc("suppress all output but warnings and errors")
    .build()
  val silent: Option = Option.builder("qq")
    .longOpt("silent")
    .desc("suppress all output but errors")
    .build()
  val help: Option = Option.builder("h")
    .longOpt("help")
    .desc("show this help message")
    .build()

  private val options by lazy {
    Options().apply {
      addOption(html)
      addOption(debug)
      addOption(root)
      addOption(quiet)
      addOption(silent)
      addOption(help)
    }
  }

  fun parse(args: Array<String>): CommandLine = try {
    DefaultParser(false).parse(options, args)
  } catch (_: ParseException) {
    showHelp()
    exitProcess(1)
  }

  fun showHelp() {
    HelpFormatter().printHelp("mod-loader\nOptions:", options)
    println("Commands:")
    Operation.descriptions.prettyColumns().forEach { println(" $it") }
  }
}