ThisBuild / scalaVersion := "2.13.16"

lazy val core = (project in file("core"))
  .settings(
    crossScalaVersions := Seq("2.13.16", "3.3.6"),
    // plugins like sbt-typelevel choose options like this
    scalacOptions ++= (if (crossScalaVersions.value.forall(_.startsWith("3."))) Seq("-only-scala3") else Seq("-cross")),
    libraryDependencies ++= Seq(
      ("com.chuusai" %% "shapeless" % "2.3.13").cross(CrossVersion.for3Use2_13),
      ("org.example" % "with-tests" % "1.0.0" % Test).classifier("tests"),
      ("org.example" %% "js-lib" % "1.0.0").cross(CrossVersion.for3Use2_13With("sjs1_", ""))
    ),
    Compile / sourceGenerators += Def.task {
      val file = (Compile / sourceManaged).value / "Generated.scala"
      IO.write(file, s"object Generated // ${scalaVersion.value}")
      Seq(file)
    }.taskValue,
    Test / sourceGenerators += Def.task[Seq[File]](sys.error("this generator fails")).taskValue,
    Compile / resourceGenerators += Def.task {
      val file = (Compile / resourceManaged).value / "conf" / "generated.txt"
      IO.write(file, "generated")
      Seq(file)
    }.taskValue,
    Test / resourceGenerators += Def.task[Seq[File]](sys.error("this generator fails")).taskValue
  )

// not aggregated, and for one version only
lazy val scala2Only = (project in file("scala2-only")).dependsOn(core).settings(publishArtifact := false)

lazy val options = (project in file("options"))
  .settings(
    scalaVersion := "3.3.6",
    versionScheme := Some("early-semver"),
    semanticdbEnabled := true,
    compileOrder := CompileOrder.JavaThenScala,
    scalacOptions += "-in-project",
    Compile / scalacOptions += "-in-compile",
    Compile / compile / scalacOptions += "-in-compile-task",
    // as Scala Native does
    Compile / scalacOptions += s"-P:scalanative:positionRelativizationPaths:${baseDirectory.value}",
    Compile / doc / scalacOptions += "-in-doc",
    Compile / javacOptions += "-javac-in-compile",
    Test / scalacOptions += "-in-test",
    Test / javacOptions += "-javac-in-test",
    Compile / packageBin / packageOptions += Package.ManifestAttributes("Automatic-Module-Name" -> "org.example.options"),
    javaOptions += "-Din=project",
    Test / fork := true,
    Test / baseDirectory := (LocalRootProject / baseDirectory).value,
    Test / javaOptions += "-Din=test"
  )

lazy val compilerPlugin213 = (project in file("compiler-plugin"))
  .settings(
    addCompilerPlugin("com.olegpy" %% "better-monadic-for" % "0.3.1"),
    publish / skip := true,
    Test / skip := true,
    Test / javaOptions += (sys.error("these options fail"): String),
    Compile / scalacOptions += "-in-compile"
  )

lazy val sbtPluginProject = (project in file("sbt-plugin"))
  .enablePlugins(SbtPlugin)
  .settings(scalaVersion := appConfiguration.value.provider.scalaProvider.version)

lazy val root = (project in file(".")).aggregate(core)

lazy val check = taskKey[Unit]("Checks the generated file of each Scala version")
check := {
  Seq("2.13.16", "3.3.6").foreach { v =>
    val exported = IO.read(file(s"target/build-export/core_$v.json"))
    val path = """"name":"compile","extends"[^}]*"managedSources":\["([^"]+)"\]""".r.findFirstMatchIn(exported).map(_.group(1))
    val content = path.map(p => IO.read(file(p)))
    assert(content.exists(_.contains(v)), s"$v: $path $content")
  }
}
