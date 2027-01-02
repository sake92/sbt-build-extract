ThisBuild / scalaVersion := "3.3.6"

// like the IntegrationTest of sbt 1
lazy val It = config("it") extend Runtime
lazy val Benchmark = config("benchmark") extend Test
// without their own sources
lazy val Slow = config("slow") extend Test
lazy val Empty = config("empty") extend Test
lazy val Tool = config("tool").hide

lazy val app = (project in file("app"))
  .configs(It, Benchmark, Slow, Empty, Tool)
  .settings(
    inConfig(It)(Defaults.testSettings),
    inConfig(Benchmark)(Defaults.configSettings),
    inConfig(Slow)(Defaults.testTasks),
    inConfig(Empty)(Defaults.testSettings),
    Compile / mainClass := Some("app.Main"),
    run / fork := true,
    run / javaOptions += "-Din=run",
    Test / javaOptions += "-Din=test",
    It / fork := true,
    It / javaOptions += "-Din=it",
    It / scalacOptions += "-in-it",
    It / sourceGenerators += Def.task {
      val file = (It / sourceManaged).value / "Generated.scala"
      IO.write(file, "object Generated")
      Seq(file)
    }.taskValue,
    Benchmark / run / javaOptions += "-Din=benchmark",
    run / envVars += "IN" -> "run",
    Test / envVars += "IN" -> "test",
    It / envVars := (sys.error("these variables fail"): Map[String, String]),
    Test / testOptions += Tests.Argument(TestFrameworks.MUnit, "--exclude-tags=Slow"),
    Test / testOptions += Tests.Argument("-v", "-a"),
    Test / testOptions += Tests.Filter(_ => true),
    dependencyOverrides += "org.typelevel" %% "cats-kernel" % "2.13.0"
  )

lazy val lib = project in file("lib")
