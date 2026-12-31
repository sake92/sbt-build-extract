package ba.sake.sbt.build.extract

import java.util.jar.Attributes
import sbt._

/** What differs in sbt 1. */
private[extract] object PluginCompat {

  // sbt 1 doesn't cache tasks
  implicit class DefOps(private val self: Def.type) extends AnyVal {
    def uncached[A](a: A): A = a
  }

  def projectPlatform(projectRef: ProjectRef): Def.Initialize[String] = Def.setting("")

  def modulePlatform(dep: ModuleID): Option[String] = None

  def licenseExport(license: (String, URL)): LicenseExport =
    LicenseExport(name = license._1, url = license._2.toString)

  def manifestAttributes(option: PackageOption): Seq[(Attributes.Name, String)] = option match {
    case Package.ManifestAttributes(attributes @ _*) => attributes
    case _                                           => Seq.empty
  }

  def toEither[A](result: Result[A]): Either[Incomplete, A] = result.toEither

  /** None if the project doesn't have the task. */
  def runProjectTask[A](key: TaskKey[A], state: State): Option[Either[Incomplete, A]] =
    Project.runTask(key, state).map { case (_, result) => result.toEither }
}
