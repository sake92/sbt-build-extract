package ba.sake.sbt.build.extract

import sbt._
import sbt.Keys._

import PluginCompat._

/** Exports configurations other than `Compile` and `Test`, e.g. `config("benchmark") extend Test`. */
private[extract] object ConfigurationSettings {

  private val standardNames = Set("compile", "test", "runtime", "provided", "optional")

  def exports(project: ResolvedProject, projectRef: ProjectRef): Def.Initialize[Task[Seq[ConfigurationExport]]] =
    project.configurations
      .filterNot(c => standardNames.contains(c.name))
      .map(c => configurationExport(project, projectRef, c))
      .foldLeft(Def.task(Def.uncached(Seq.empty[ConfigurationExport]))) { (all, next) =>
        Def.task(Def.uncached(all.value ++ next.value))
      }

  /** None if it doesn't have its own source files: many configurations only hold settings or JARs of a tool. */
  private def configurationExport(
      project: ResolvedProject,
      projectRef: ProjectRef,
      config: Configuration
  ): Def.Initialize[Task[Option[ConfigurationExport]]] = Def.taskDyn {
    val standardDirs =
      (projectRef / Compile / unmanagedSourceDirectories).value ++ (projectRef / Test / unmanagedSourceDirectories).value
    // inherited from the configuration it extends, unless it has its own settings. Undefined if it doesn't extend any
    val dirs = (projectRef / config / unmanagedSourceDirectories).?.value.getOrElse(Seq.empty).diff(standardDirs)
    if (dirs.exists(hasSources)) ownExport(project, projectRef, config, dirs)
    else Def.task(Def.uncached(Option.empty[ConfigurationExport]))
  }

  private def ownExport(
      project: ResolvedProject,
      projectRef: ProjectRef,
      config: Configuration,
      dirs: Seq[File]
  ): Def.Initialize[Task[Option[ConfigurationExport]]] = {
    val isTest = hasOwnTests(project, config)
    val runOrTest = if (isTest) test.key else run.key
    val scope = projectRef / config / runOrTest
    Def.task(Def.uncached {
      val log = streams.value.log
      def orWarn(result: Either[Incomplete, Seq[String]], what: String): Seq[String] = result match {
        case Right(options) => options
        case Left(_) => // sbt logs the reason
          log.warn(s"Failed to get $what of ${project.id} in ${config.name}")
          Seq.empty
      }
      val scalacOptionsValue =
        orWarn(toEither((projectRef / config / compile / scalacOptions).result.value), "scalacOptions")
      val javaOptionsValue = orWarn(toEither((scope / javaOptions).result.value), "javaOptions")
      Option(ConfigurationExport(
        name = config.name,
        extendsConfigurations = allExtended(config).map(_.name).distinct,
        isTest = isTest,
        sourceDirs = dirs.map(_.getAbsolutePath),
        resourceDirs = (projectRef / config / unmanagedResourceDirectories).?.value
          .getOrElse(Seq.empty)
          .diff((projectRef / Compile / unmanagedResourceDirectories).value)
          .diff((projectRef / Test / unmanagedResourceDirectories).value)
          .map(_.getAbsolutePath),
        javacOptions = (projectRef / config / compile / javacOptions).value,
        scalacOptions = BuildStructureExportPlugin.withoutSbtOptions(
          scalacOptionsValue,
          (projectRef / config / compile / semanticdbOptions).value
        ),
        fork = (scope / fork).value,
        javaOptions = javaOptionsValue,
        baseDirectory = (scope / baseDirectory).value.getAbsolutePath
      ))
    })
  }

  private def allExtended(config: Configuration): Seq[Configuration] =
    config.extendsConfigs.toSeq.flatMap(c => c +: allExtended(c))

  private def hasOwnTests(project: ResolvedProject, config: Configuration): Boolean =
    project.settings.exists { setting =>
      setting.key.key.label == definedTests.key.label && (setting.key.scope.config match {
        case Select(key) => key.name == config.name
        case _           => false
      })
    }

  private def hasSources(dir: File): Boolean =
    (dir ** ("*.scala" || "*.java")).get().exists(_.isFile)
}
