package ba.sake.sbt.build.extract

import sbt._
import sbt.Keys._

import PluginCompat._

/** Reads settings of the Scala.js and Scala Native plugins.
  *
  * Without depending on those plugins: every build that is exported would download them, and their versions could be
  * different from the ones it uses. So their keys are found by name, and the values are read with reflection.
  */
private[extract] object PlatformSettings {

  def scalaJs(project: ResolvedProject, ref: ProjectRef): Def.Initialize[Task[Option[ScalaJsExport]]] =
    Def.task(Def.uncached {
      val log = streams.value.log
      val extracted = Project.extract(state.value)
      if (!hasPlugin(project, "ScalaJSPlugin")) None
      else
        orWarn(log, project, "scalaJSLinkerConfig") {
          val key = SettingKey(findKey(extracted, "scalaJSLinkerConfig").asInstanceOf[AttributeKey[Any]])
          val config = extracted.get(ref / Compile / key)
          ScalaJsExport(moduleKind = read(config, "moduleKind").toString)
        }
    })

  def scalaNative(project: ResolvedProject, ref: ProjectRef): Def.Initialize[Task[Option[ScalaNativeExport]]] =
    Def.taskDyn {
      val log = streams.value.log
      val extracted = Project.extract(state.value)
      val key =
        if (!hasPlugin(project, "ScalaNativePlugin")) None
        else orWarn(log, project, "nativeConfig")(findKey(extracted, "nativeConfig").asInstanceOf[AttributeKey[Task[Any]]])
      key match {
        case None => Def.task(Def.uncached(Option.empty[ScalaNativeExport]))
        case Some(attributeKey) =>
          val nativeConfig = ref / Compile / TaskKey(attributeKey)
          Def.task(Def.uncached {
            val result = toEither(nativeConfig.result.value)
            orWarn(log, project, "nativeConfig") {
              val config = result.fold(inc => throw inc, identity)
              ScalaNativeExport(
                multithreading = read(config, "multithreading").asInstanceOf[Option[Boolean]],
                gc = read(config, "gc").toString,
                mode = read(config, "mode").toString,
                lto = read(config, "lto").toString
              )
            }
          })
      }
    }

  private def hasPlugin(project: ResolvedProject, name: String): Boolean =
    project.autoPlugins.exists(_.label.split('.').last.stripSuffix("$") == name)

  private def findKey(extracted: Extracted, name: String): AttributeKey[_] =
    extracted.structure.settings
      .map(_.key.key)
      .find(_.label == name)
      .getOrElse(throw new NoSuchElementException(s"no setting $name"))

  private def read(config: Any, property: String): Any =
    config.getClass.getMethod(property).invoke(config)

  // other versions of these plugins can be different, that shouldn't fail the export
  private def orWarn[A](log: Logger, project: ResolvedProject, setting: String)(value: => A): Option[A] =
    try Some(value)
    catch {
      case scala.util.control.NonFatal(e) =>
        log.warn(s"Failed to read $setting of ${project.id}: $e")
        None
    }
}
