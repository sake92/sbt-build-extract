package ba.sake.sbt.build.extract

import java.util.jar.Attributes
import sbt.*
import sbt.Keys.*

/** What differs in sbt 2. */
private[extract] object PluginCompat {

  def projectPlatform(projectRef: ProjectRef): Def.Initialize[String] = projectRef / platform

  def modulePlatform(dep: ModuleID): Option[String] = dep.platformOpt

  def licenseExport(license: License): LicenseExport =
    LicenseExport(name = license.spdxId, url = license.uri.toString)

  def manifestAttributes(option: PackageOption): Seq[(Attributes.Name, String)] = option match {
    case PackageOption.ManifestAttributes(attributes*) => attributes
    case _                                             => Seq.empty
  }

  def toEither[A](result: Result[A]): Either[Incomplete, A] = result.toEither

  /** None if the project doesn't have the task. */
  def runProjectTask[A](key: TaskKey[A], state: State): Option[Either[Incomplete, A]] =
    Project.extract(state).runTaskUnhandled(key, state).map { case (_, result) => result.toEither }
}
