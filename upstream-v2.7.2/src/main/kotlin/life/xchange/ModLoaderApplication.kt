package life.xchange

import org.koin.core.annotation.ComponentScan
import org.koin.core.annotation.Module

@Module
@ComponentScan("life.xchange.settings")
class SettingsModule

@Module
@ComponentScan("life.xchange.server")
class ServerModule

@Module
@ComponentScan("life.xchange.logging")
class LoggingModule

@Module(includes = [ServerModule::class, SettingsModule::class, LoggingModule::class])
@ComponentScan("life.xchange.ui")
class UiModule

@Module(includes = [ServerModule::class, SettingsModule::class, LoggingModule::class])
@ComponentScan("life.xchange.cli")
class CliModule