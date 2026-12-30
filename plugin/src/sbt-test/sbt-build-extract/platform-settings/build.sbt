import scala.scalanative.build.{GC, LTO, Mode}

ThisBuild / scalaVersion := "3.3.6"

lazy val jvm = project

lazy val js = project.enablePlugins(ScalaJSPlugin)

lazy val jsModule = project
  .enablePlugins(ScalaJSPlugin)
  .settings(scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) })

lazy val native = project.enablePlugins(ScalaNativePlugin)

lazy val nativeThreads = project
  .enablePlugins(ScalaNativePlugin)
  .settings(
    nativeConfig ~= { _.withMultithreading(true).withGC(GC.commix).withLTO(LTO.thin) },
    Compile / nativeConfig ~= { _.withMode(Mode.releaseFast) }
  )
