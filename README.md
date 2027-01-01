# sbt-build-extract

Extracts build structure of sbt projects.

## Usage

It works with sbt 1 (1.9 or newer) and sbt 2. Add to your `project/plugins.sbt`:
```scala
addSbtPlugin("ba.sake" % "sbt-build-extract" % "0.1.1")
libraryDependencies += "ba.sake" %% "sbt-build-extract-core" % "0.1.1"
```

### Snapshots

Every push to `main` publishes a snapshot, with a unique version per commit (e.g. `0.1.0+3-1234abcd-SNAPSHOT`).
To use one, add the snapshots repository to your `project/plugins.sbt`:
```scala
resolvers += "Central snapshots" at "https://central.sonatype.com/repository/maven-snapshots/"
```

### Exporting

Run
```bash
sbt> exportAllBuildStructures
```

This will generate files inside `target/build-export` folder, for example:
```
myproject1_3.3.4.json
myproject2_3.3.4.json
```

Each of these files contains the build structure of a subproject in JSON format, with the Scala version included in the filename.
For cross-compiled projects (those with `crossScalaVersions`), the plugin exports a separate file per Scala version.
The export also runs `sourceGenerators` and `resourceGenerators`, the files they make are in `managedSources`, `managedResources` and the same fields for tests.
For example if `myproject1` depends on `myproject2`, the `myproject1_3.3.4.json` file will contain something like this:
```json
{
    "artifactClassifier": null,
    "artifactName": "hepek",
    "artifactType": "jar",
    "automaticModuleName": null,
    "base": "/projects/hepek",
    "description": "Hepek SSG",
    "developers": [
        {
          "email": "sakib@sake.ba",
          "id": "sake92",
          "name": "Sakib Hadžiavdić",
          "url": "https://sake.ba"
        }
    ],
    "externalDependencies": [
      {
        "organization": "org.scala-lang",
        "name": "scala3-library",
        "revision": "3.3.4",
        "extraAttributes": {},
        "artifacts": [],
        "configurations": null,
        "excludes": [],
        "crossVersion": "binary",
        "platformOpt": null,
        "isChanging": false,
        "isTransitive": true,
        "isForce": false,
        "branchName": null
      },
      {
        "organization": "org.scalameta",
        "name": "munit",
        "revision": "1.0.2",
        "extraAttributes": {},
        "artifacts": [],
        "configurations": "test",
        "excludes": [],
        "crossVersion": "binary",
        "platformOpt": null,
        "isChanging": false,
        "isTransitive": true,
        "isForce": false,
        "branchName": null
      }
    ],
    "homepage": "https://sake92.github.io/hepek",
    "id": "hepekSSG",
    "interProjectDependencies": [
        {
            "project": "myproject2",
            "configuration": "default"
        }
    ],
    "javacOptions": [
    ],
    "licenses": [
        {
          "name": "Apache-2.0",
          "url": "http://www.apache.org/licenses/LICENSE-2.0"
        }
    ],
    "managedSourceDirs": [
        "/projects/hepek/target/scala-3.3.4/src_managed/main"
    ],
    "managedSources": [
    ],
    "name": "hepek",
    "organization": "ba.sake",
    "publishSkip": false,
    "repositories": [
      "https://oss.sonatype.org/content/repositories/snapshots"
    ],
    "scalacOptions": [
        "-deprecation",
        "-Yretain-trees",
        "-Wunused:all"
    ],
    "scalaJs": null,
    "scalaNative": null,
    "semanticdbEnabled": false,
    "compileOrder": "Mixed",
    "isSbtPlugin": false,
    "mainClass": null,
    "runFork": false,
    "runJavaOptions": [],
    "testJavacOptions": [],
    "testScalacOptions": [
        "-deprecation",
        "-Yretain-trees",
        "-Wunused:all"
    ],
    "testFork": false,
    "testJavaOptions": [],
    "testBaseDirectory": "/home/user/projects/hepek/hepek-core",
    "testSkip": false,
    "configurations": [
        {
          "name": "it",
          "extendsConfigurations": ["runtime", "compile"],
          "isTest": true,
          "sourceDirs": ["/home/user/projects/hepek/hepek-core/src/it/scala"],
          "resourceDirs": ["/home/user/projects/hepek/hepek-core/src/it/resources"],
          "javacOptions": [],
          "scalacOptions": [],
          "fork": false,
          "javaOptions": [],
          "baseDirectory": "/home/user/projects/hepek/hepek-core"
        }
    ],
    "scalaVersion": "3.3.4",
    "scmInfo": {
        "browseUrl": "https://github.com/sake92/hepek",
        "connection": "scm:git:git@github.com:sake92/hepek.git",
        "devConnection": null
    },
    "version": "0.0.1-SNAPSHOT",
    "versionScheme": "early-semver"
}
```
