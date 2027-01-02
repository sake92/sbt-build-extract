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
        val configurationsByRef = loadedBuild.value.allProjectRefs.map { case (ref, p) => ref -> p.configurations }.toMap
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
              ref / Compile / packageBin / mainClass := Def.uncached(None)
            ) ++ configurationsByRef(ref).map { config =>
              // sbt compiles the project to find them, and uses them if the build doesn't set mainClass
              ref / config / discoveredMainClasses := Def.uncached(Seq.empty[String])
            }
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
          val externalDependencies = (projectRef / libraryDependencies).value.map(dependencyExport(_, platformValue))
          val dependencyOverridesValue =
            (projectRef / dependencyOverrides).value.toSeq.map(dependencyExport(_, platformValue))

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
            scalaVersion = (projectRef / scalaVersion).value,
            isSbtPlugin = (projectRef / sbtPlugin).value,
            configurations = configurationsValue,
            scalaJs = scalaJsValue,
            scalaNative = scalaNativeValue,
            interProjectDependencies = interProjectDependencies,
            externalDependencies = externalDependencies,
            dependencyOverrides = dependencyOverridesValue,
            repositories = repositories,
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

  private def dependencyExport(dep: ModuleID, projectPlatform: String): DependencyExport =
    DependencyExport(
      name = dep.name,
      organization = dep.organization,
      revision = dep.revision,
      crossVersion = crossVersionExport(dep.crossVersion),
      extraAttributes = dep.extraAttributes,
      artifacts = dep.explicitArtifacts.map { a =>
        DependencyArtifactExport(name = a.name, artifactType = a.`type`, extension = a.extension, classifier = a.classifier)
      },
      excludes = dep.exclusions.map(excl => DependencyExcludeExport(organization = excl.organization, name = excl.name)),
      configurations = dep.configurations,
      platformOpt = platformExport(dep, projectPlatform),
      isChanging = dep.isChanging,
      isTransitive = dep.isTransitive,
      isForce = dep.isForce,
      branchName = dep.branchName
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
