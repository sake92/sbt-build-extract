# sbt-build-extract

Extracts build structure of sbt projects.

## Usage

It works with sbt 1 (1.9 or newer) and sbt 2. Add to your `project/plugins.sbt`:
```scala
addSbtPlugin("ba.sake" % "sbt-build-extract" % "0.3.0")
libraryDependencies += "ba.sake" %% "sbt-build-extract-core" % "0.3.0"
```

### Snapshots

Every push to `main` publishes a snapshot, with a unique version per commit (e.g. `0.3.0+3-1234abcd-SNAPSHOT`).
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
The export also runs `sourceGenerators` and `resourceGenerators`, the files they make are in `managedSources` and `managedResources`.

`configurations` always has `compile` and `test`. Others, like `IntegrationTest` or `config("benchmark")`, are there if they have their own source files.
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
    "dependencyOverrides": [],
    "homepage": "https://sake92.github.io/hepek",
    "id": "hepekSSG",
    "interProjectDependencies": [
        {
            "project": "myproject2",
            "configuration": "default"
        }
    ],
    "licenses": [
        {
          "name": "Apache-2.0",
          "url": "http://www.apache.org/licenses/LICENSE-2.0"
        }
    ],
    "name": "hepek",
    "organization": "ba.sake",
    "publishSkip": false,
    "repositories": [
      "https://oss.sonatype.org/content/repositories/snapshots"
    ],
    "scalaJs": null,
    "scalaNative": null,
    "isSbtPlugin": false,
    "configurations": [
        {
          "name": "compile",
          "extends": [],
          "isTest": false,
          "skip": false,
          "mainClass": null,
          "fork": false,
          "javaOptions": [],
          "baseDirectory": "/projects/hepek",
          "semanticdbEnabled": false,
          "compileOrder": "Mixed",
          "javacOptions": [],
          "scalacOptions": ["-deprecation", "-Yretain-trees", "-Wunused:all"],
          "sourceDirs": ["/projects/hepek/src/main/scala"],
          "resourceDirs": ["/projects/hepek/src/main/resources"],
          "managedSourceDirs": ["/projects/hepek/target/scala-3.3.4/src_managed/main"],
          "managedSources": [],
          "managedResourceDirs": ["/projects/hepek/target/scala-3.3.4/resource_managed/main"],
          "managedResources": [],
          "envVars": {},
          "testArguments": []
        },
        {
          "name": "test",
          "extends": ["runtime", "compile"],
          "isTest": true,
          "skip": false,
          "mainClass": null,
          "fork": false,
          "javaOptions": [],
          "baseDirectory": "/projects/hepek",
          "semanticdbEnabled": false,
          "compileOrder": "Mixed",
          "javacOptions": [],
          "scalacOptions": ["-deprecation", "-Yretain-trees", "-Wunused:all"],
          "sourceDirs": ["/projects/hepek/src/test/scala"],
          "resourceDirs": ["/projects/hepek/src/test/resources"],
          "managedSourceDirs": ["/projects/hepek/target/scala-3.3.4/src_managed/test"],
          "managedSources": [],
          "managedResourceDirs": ["/projects/hepek/target/scala-3.3.4/resource_managed/test"],
          "managedResources": [],
          "envVars": {"MY_ENV": "test"},
          "testArguments": [
            {"frameworks": ["munit.Framework"], "arguments": ["--exclude-tags=Slow"]}
          ]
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
