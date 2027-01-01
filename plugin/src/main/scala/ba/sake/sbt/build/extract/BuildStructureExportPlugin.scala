package ba.sake.sbt.build.extract

import sbt._
import sbt.Keys._
import sbt.librarymanagement.{For2_13Use3, For3Use2_13}

import PluginCompat._

object BuildStructureExportPlugin extends AutoPlugin {
  override def trigger = allRequirements

  object autoImport {
    val exportBuildStructure =
      taskKey[Unit]("Exports the current project in JSON format with dependencies and compiler options")
    val exportAllBuildStructures =
      taskKey[Unit]("Exports all loaded projects in JSON format, regardless of aggregation")
  }

  import autoImport._

  override lazy val buildSettings = Seq(
    exportAllBuildStructures := Def.uncached {
      Def.task {
        val st = state.value
        val extracted = Project.extract(st)
        val allRefs = loadedBuild.value.allProjectRefs.map(_._1)
        val log = streams.value.log

        val versionsByRef = allRefs.map { ref =>
          val crossVersions = extracted.get(ref / crossScalaVersions)
          ref -> (if (crossVersions.nonEmpty) crossVersions else Seq(extracted.get(ref / scalaVersion)))
        }

        versionsByRef.flatMap(_._2).distinct.foreach { v =>
          val refs = versionsByRef.collect { case (ref, versions) if versions.contains(v) => ref -> versions }
          // like `++v`, all projects are switched together, which also loads the build only once per version.
          // crossScalaVersions is set because sbt's default for it is just the project's scalaVersion,
          // and plugins like sbt-typelevel choose options by it
          val settings = refs.flatMap { case (ref, versions) =>
            Seq(
              ref / scalaVersion := v,
              ref / scalaBinaryVersion := binaryScalaVersion(v),
              ref / crossScalaVersions := versions,
              // packageOptions needs it, and sbt compiles the project to find it
              ref / Compile / packageBin / mainClass := Def.uncached(None),
              // sbt compiles the project to find them, and uses them if the build doesn't set mainClass
              ref / Compile / discoveredMainClasses := Def.uncached(Seq.empty[String])
            )
          }
          val newState = extracted.appendWithSession(settings, st)
          refs.foreach { case (ref, _) =>
            log.info(s"Exporting $ref for Scala $v...")
            runProjectTask(ref / exportBuildStructure, newState) match {
              case Some(Left(inc)) => log.error(s"Failed to export $ref for $v: $inc")
              case None            => log.warn(s"Export task not found for $ref")
              case _               => // success
            }
          }
        }
      }.value
    }
  )

  override lazy val projectSettings = Seq(
    exportBuildStructure := Def.uncached {
      Def.taskDyn {
        val log = streams.value.log

        val project = thisProject.value
        val projectRef = thisProjectRef.value
        log.info(s"Extracting information for project ${project.id}...")

        Def.task {
          val interProjectDependencies = project.dependencies.map { dep =>
            InterProjectDependencyExport(
              project = dep.project.project,
              configuration = dep.configuration.getOrElse("default")
            )
          }
          val repositories = (projectRef / resolvers).value
            .collect { case mr: MavenRepository =>
              mr.root
            }
          val artifactValue = (projectRef / artifact).value
          val platformValue = projectPlatform(projectRef).value
          val descriptionValue = (projectRef / description).value
          val developerExports = (projectRef / developers).value.map { d =>
            DeveloperExport(id = d.id, name = d.name, email = d.email, url = d.url.toString)
          }
          val licenseExports = (projectRef / licenses).value.map(licenseExport)
          val scmInfoExport = (projectRef / scmInfo).value.map { info =>
            ScmInfoExport(
              browseUrl = info.browseUrl.toString,
              connection = info.connection,
              devConnection = info.devConnection
            )
          }

          // main project
          val externalDependencies = {
            (projectRef / libraryDependencies).value.map { dep =>
              val excludes = dep.exclusions.map { excl =>
                DependencyExcludeExport(organization = excl.organization, name = excl.name)
              }
              DependencyExport(
                name = dep.name,
                organization = dep.organization,
                revision = dep.revision,
                crossVersion = crossVersionExport(dep.crossVersion),
                extraAttributes = dep.extraAttributes,
                artifacts = dep.explicitArtifacts.map { a =>
                  DependencyArtifactExport(name = a.name, artifactType = a.`type`, extension = a.extension, classifier = a.classifier)
                },
                excludes = excludes,
                configurations = dep.configurations,
                platformOpt = platformExport(dep, platformValue),
                isChanging = dep.isChanging,
                isTransitive = dep.isTransitive,
                isForce = dep.isForce,
                branchName = dep.branchName
              )
            }
          }

          // a generator that fails shouldn't fail the whole export
          def generated(result: Either[Incomplete, Seq[File]], what: String): Seq[String] = result match {
            case Right(files) => files.map(_.getAbsolutePath)
            case Left(inc) =>
              log.warn(s"Failed to generate $what of ${project.id}: $inc")
              Seq.empty
          }
          val managedSourcesValue = generated(toEither((projectRef / Compile / managedSources).result.value), "main sources")
          val testManagedSourcesValue = generated(toEither((projectRef / Test / managedSources).result.value), "test sources")
          val managedResourcesValue =
            generated(toEither((projectRef / Compile / managedResources).result.value), "main resources")
          val testManagedResourcesValue =
            generated(toEither((projectRef / Test / managedResources).result.value), "test resources")

          // What the compiler gets: builds also set options in `Compile` or `Compile / compile`. sbt looks for compiler
          // plugins in the resolved dependencies there, which shouldn't fail the export either.
          val semanticdbOptionsValue = (projectRef / Compile / compile / semanticdbOptions).value
          val testSemanticdbOptionsValue = (projectRef / Test / compile / semanticdbOptions).value
          val projectScalacOptions = (projectRef / scalacOptions).value
          def compilerOptions(
              result: Either[Incomplete, Seq[String]],
              semanticdbOptions: Seq[String],
              scope: String
          ): Seq[String] = result match {
            case Right(options) => withoutSbtOptions(options, semanticdbOptions)
            case Left(_) => // sbt logs the reason
              log.warn(s"Failed to get scalacOptions of ${project.id} in $scope, only exporting those of the project")
              projectScalacOptions
          }
          val scalacOptionsValue = compilerOptions(
            toEither((projectRef / Compile / compile / scalacOptions).result.value),
            semanticdbOptionsValue,
            "Compile"
          )
          val testScalacOptionsValue = compilerOptions(
            toEither((projectRef / Test / compile / scalacOptions).result.value),
            testSemanticdbOptionsValue,
            "Test"
          )

          // can depend on other tasks, e.g. on a classpath
          val testJavaOptionsValue = toEither((projectRef / Test / test / javaOptions).result.value) match {
            case Right(options) => options
            case Left(_) => // sbt logs the reason
              log.warn(s"Failed to get javaOptions of ${project.id} in Test")
              Seq.empty[String]
          }

          val runJavaOptionsValue = toEither((projectRef / Compile / run / javaOptions).result.value) match {
            case Right(options) => options
            case Left(_) => // sbt logs the reason
              log.warn(s"Failed to get javaOptions of ${project.id} in run")
              Seq.empty[String]
          }
          val mainClassValue = toEither((projectRef / Compile / run / mainClass).result.value) match {
            case Right(value) => value
            case Left(_) => // sbt logs the reason
              log.warn(s"Failed to get mainClass of ${project.id}")
              None
          }
          val configurationsValue = ConfigurationSettings.exports(project, projectRef).value

          val automaticModuleNameValue = toEither((projectRef / Compile / packageBin / packageOptions).result.value) match {
            case Right(options) => manifestAttribute(options, "Automatic-Module-Name")
            case Left(_) => // sbt logs the reason
              log.warn(s"Failed to get packageOptions of ${project.id}")
              None
          }

          val scalaJsValue = PlatformSettings.scalaJs(project, projectRef).value
          val scalaNativeValue = PlatformSettings.scalaNative(project, projectRef).value

          val projectExport = ProjectExport(
            id = project.id,
            base = project.base.getAbsolutePath,
            name = (projectRef / name).value,
            javacOptions = (projectRef / Compile / compile / javacOptions).value,
            scalaVersion = (projectRef / scalaVersion).value,
            scalacOptions = scalacOptionsValue,
            semanticdbEnabled = (projectRef / Compile / semanticdbEnabled).value,
            compileOrder = (projectRef / Compile / compile / compileOrder).value.toString,
            isSbtPlugin = (projectRef / sbtPlugin).value,
            mainClass = mainClassValue,
            runFork = (projectRef / Compile / run / fork).value,
            runJavaOptions = runJavaOptionsValue,
            testJavacOptions = (projectRef / Test / compile / javacOptions).value,
            testScalacOptions = testScalacOptionsValue,
            testFork = (projectRef / Test / test / fork).value,
            testJavaOptions = testJavaOptionsValue,
            testBaseDirectory = (projectRef / Test / test / baseDirectory).value.getAbsolutePath,
            testSkip = (projectRef / Test / skip).value,
            configurations = configurationsValue,
            scalaJs = scalaJsValue,
            scalaNative = scalaNativeValue,
            interProjectDependencies = interProjectDependencies,
            externalDependencies = externalDependencies,
            repositories = repositories,
            sourceDirs = (projectRef / Compile / sourceDirectories).value.map(_.getAbsolutePath),
            testSourceDirs = (projectRef / Test / sourceDirectories).value.map(_.getAbsolutePath),
            resourceDirs = (projectRef / Compile / resourceDirectories).value.map(_.getAbsolutePath),
            testResourceDirs = (projectRef / Test / resourceDirectories).value.map(_.getAbsolutePath),
            managedSourceDirs = (projectRef / Compile / managedSourceDirectories).value.map(_.getAbsolutePath),
            testManagedSourceDirs = (projectRef / Test / managedSourceDirectories).value.map(_.getAbsolutePath),
            managedSources = managedSourcesValue,
            testManagedSources = testManagedSourcesValue,
            managedResourceDirs = (projectRef / Compile / managedResourceDirectories).value.map(_.getAbsolutePath),
            testManagedResourceDirs = (projectRef / Test / managedResourceDirectories).value.map(_.getAbsolutePath),
            managedResources = managedResourcesValue,
            testManagedResources = testManagedResourcesValue,
            plugins = project.autoPlugins.map(_.label),
            // publish stuff
            publishSkip = (projectRef / publish / skip).value || !(projectRef / Compile / packageBin / publishArtifact).value,
            automaticModuleName = automaticModuleNameValue,
            organization = (projectRef / organization).value,
            artifactName = artifactValue.name,
            artifactType = artifactValue.`type`,
            artifactClassifier = artifactValue.classifier,
            version = (projectRef / version).value,
            versionScheme = (projectRef / versionScheme).value,
            description = descriptionValue,
            homepage = (projectRef / homepage).value.map(_.toString),
            developers = developerExports,
            licenses = licenseExports,
            scmInfo = scmInfoExport
          )

          val res = upickle.default.write(projectExport)
          sbt.IO.write(file(s"target/build-export/${projectExport.id}_${projectExport.scalaVersion}.json"), res)
        }
      }.value
    }
  )

  private def manifestAttribute(options: Seq[PackageOption], name: String): Option[String] =
    options.flatMap(PluginCompat.manifestAttributes).collectFirst { case (key, value) if key.toString == name => value }

  @scala.annotation.nowarn("cat=deprecation")
  private def crossVersionExport(cv: sbt.librarymanagement.CrossVersion): CrossVersionExport = cv match {
    case _: CrossVersion.Binary   => CrossVersionExport.Binary
    case _: CrossVersion.Full     => CrossVersionExport.Full
    case _: CrossVersion.Constant => CrossVersionExport.Constant
    case _: CrossVersion.Patch    => CrossVersionExport.Patch
    case _: For3Use2_13           => CrossVersionExport.For3Use2_13
    case _: For2_13Use3           => CrossVersionExport.For2_13Use3
    case CrossVersion.Disabled    => CrossVersionExport.Disabled
    case _                        => CrossVersionExport.Unknown
  }

  // the JARs of compiler plugins, which are in `externalDependencies`, and the source directories of Scala Native projects
  private val sbtOptionPrefixes = Seq("-Xplugin:", "-P:scalanative:positionRelativizationPaths:")

  /** Without what sbt and its plugins add for their own settings, like `semanticdbEnabled`: it has paths of this machine. */
  private[extract] def withoutSbtOptions(options: Seq[String], semanticdbOptions: Seq[String]): Seq[String] =
    options.diff(semanticdbOptions).filterNot(option => sbtOptionPrefixes.exists(prefix => option.startsWith(prefix)))

  private def binaryScalaVersion(version: String): String = {
    if (version.startsWith("3.")) "3"
    else version.split('.').take(2).mkString(".")
  }

  private def platformExport(dep: ModuleID, projectPlatform: String): Option[PlatformExport] = {
    val platform = modulePlatform(dep).getOrElse(projectPlatform)
    dep.crossVersion match {
      case _: CrossVersion.Binary | _: CrossVersion.Full if platform.contains("sjs") => Some(PlatformExport.ScalaJS)
      case _: CrossVersion.Binary | _: CrossVersion.Full if platform.contains("native") =>
        Some(PlatformExport.ScalaNative)
      case b: CrossVersion.Binary if b.prefix.contains("sjs") || b.suffix.contains("sjs") =>
        Some(PlatformExport.ScalaJS)
      case b: CrossVersion.Binary if b.prefix.contains("native") || b.suffix.contains("native") =>
        Some(PlatformExport.ScalaNative)
      case f: CrossVersion.Full if f.prefix.contains("sjs") || f.suffix.contains("sjs") => Some(PlatformExport.ScalaJS)
      case f: CrossVersion.Full if f.prefix.contains("native") || f.suffix.contains("native") =>
        Some(PlatformExport.ScalaNative)
      case c: For3Use2_13 => platformOfPrefix(c.prefix)
      case c: For2_13Use3 => platformOfPrefix(c.prefix)
      case _              => None
    }
  }

  private def platformOfPrefix(prefix: String): Option[PlatformExport] =
    if (prefix.contains("sjs")) Some(PlatformExport.ScalaJS)
    else if (prefix.contains("native")) Some(PlatformExport.ScalaNative)
    else None
}
