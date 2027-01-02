package ba.sake.sbt.build.extract

import sbt._
import sbt.Keys._

import PluginCompat._

/** Exports `Compile`, `Test`, and other configurations that have their own source files, e.g.
  * `config("benchmark") extend Test`.
  */
private[extract] object ConfigurationSettings {

  // `Runtime`, `Provided` and `Optional` never have their own sources
  private val standardNames = Set("compile", "test", "runtime", "provided", "optional")

  def exports(project: ResolvedProject, projectRef: ProjectRef): Def.Initialize[Task[Seq[ConfigurationExport]]] = {
    val standard = Seq(Compile, Test).map(c => configurationExport(project, projectRef, c))
    val custom = project.configurations
      .filterNot(c => standardNames.contains(c.name))
      .map(c => customExport(project, projectRef, c))
    (standard ++ custom).foldLeft(Def.task(Def.uncached(Seq.empty[ConfigurationExport]))) { (all, next) =>
      Def.task(Def.uncached(all.value ++ next.value))
    }
  }

  /** None if it doesn't have its own source files: many configurations only hold settings or JARs of a tool. */
  private def customExport(
      project: ResolvedProject,
      projectRef: ProjectRef,
      config: Configuration
  ): Def.Initialize[Task[Option[ConfigurationExport]]] = Def.taskDyn {
    val standardDirs =
      (projectRef / Compile / unmanagedSourceDirectories).value ++ (projectRef / Test / unmanagedSourceDirectories).value
    // inherited from the configuration it extends, unless it has its own settings. Undefined if it doesn't extend any
    val dirs = (projectRef / config / unmanagedSourceDirectories).?.value.getOrElse(Seq.empty).diff(standardDirs)
    if (dirs.exists(hasSources)) configurationExport(project, projectRef, config)
    else Def.task(Def.uncached(Option.empty[ConfigurationExport]))
  }

  private def configurationExport(
      project: ResolvedProject,
      projectRef: ProjectRef,
      config: Configuration
  ): Def.Initialize[Task[Option[ConfigurationExport]]] = {
    val isTest = config.name == Test.name || hasOwnTests(project, config)
    val runOrTest = if (isTest) test.key else run.key
    val scope = projectRef / config / runOrTest
    Def.task(Def.uncached {
      val log = streams.value.log
      // one that fails shouldn't fail the whole export
      def orWarn[A](result: Either[Incomplete, A], what: String, default: => A): A = result match {
        case Right(value) => value
        case Left(_) => // sbt logs the reason
          log.warn(s"Failed to get $what of ${project.id} in ${config.name}")
          default
      }
      def paths(files: Option[Seq[File]]): Seq[String] = files.getOrElse(Seq.empty).map(_.getAbsolutePath)

      val mainClassValue = toEither((projectRef / config / run / mainClass).?.result.value)
      val javaOptionsValue = toEither((scope / javaOptions).result.value)
      val envVarsValue = toEither((scope / envVars).result.value)
      // not those of `test`: in sbt 2 it is incremental, so they need the compiled tests
      val testOptionsValue = toEither((projectRef / config / testOptions).?.result.value)
      // What the compiler gets: builds also set options in `Compile` or `Compile / compile`. sbt looks for compiler
      // plugins in the resolved dependencies there, which can fail.
      val scalacOptionsValue = toEither((projectRef / config / compile / scalacOptions).result.value)
        .map(withoutSbtOptions(_, (projectRef / config / compile / semanticdbOptions).value))
      val projectScalacOptions = (projectRef / scalacOptions).value
      val managedSourcesValue = toEither((projectRef / config / managedSources).?.result.value)
      val managedResourcesValue = toEither((projectRef / config / managedResources).?.result.value)

      Option(
        ConfigurationExport(
          name = config.name,
          `extends` = allExtended(config).map(_.name).distinct,
          isTest = isTest,
          skip = (projectRef / config / skip).value,
          mainClass = orWarn(mainClassValue, "mainClass", None).flatten,
          fork = (scope / fork).value,
          javaOptions = orWarn(javaOptionsValue, "javaOptions", Seq.empty),
          baseDirectory = (scope / baseDirectory).value.getAbsolutePath,
          semanticdbEnabled = (projectRef / config / semanticdbEnabled).value,
          compileOrder = (projectRef / config / compile / compileOrder).value.toString,
          javacOptions = (projectRef / config / compile / javacOptions).value,
          scalacOptions = orWarn(scalacOptionsValue, "scalacOptions, only exporting those of the project,", projectScalacOptions),
          sourceDirs = paths((projectRef / config / sourceDirectories).?.value),
          resourceDirs = paths((projectRef / config / resourceDirectories).?.value),
          managedSourceDirs = paths((projectRef / config / managedSourceDirectories).?.value),
          managedSources = paths(orWarn(managedSourcesValue, "generated sources", None)),
          managedResourceDirs = paths((projectRef / config / managedResourceDirectories).?.value),
          managedResources = paths(orWarn(managedResourcesValue, "generated resources", None)),
          envVars = orWarn(envVarsValue, "envVars", Map.empty),
          testArguments =
            if (isTest) testArguments(orWarn(testOptionsValue, "testOptions", None).getOrElse(Seq.empty)) else Seq.empty
        )
      )
    })
  }

  private def testArguments(options: Seq[TestOption]): Seq[TestArgumentsExport] =
    options.collect { case Tests.Argument(framework, arguments) =>
      TestArgumentsExport(frameworks = framework.toSeq.flatMap(_.implClassNames), arguments = arguments)
    }

  // the JARs of compiler plugins, which are in `externalDependencies`, and the source directories of Scala Native projects
  private val sbtOptionPrefixes = Seq("-Xplugin:", "-P:scalanative:positionRelativizationPaths:")

  /** Without what sbt and its plugins add for their own settings, like `semanticdbEnabled`: it has paths of this machine. */
  private def withoutSbtOptions(options: Seq[String], semanticdbOptions: Seq[String]): Seq[String] =
    options.diff(semanticdbOptions).filterNot(option => sbtOptionPrefixes.exists(prefix => option.startsWith(prefix)))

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
