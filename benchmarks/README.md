# Measuring configuration saves, reloads and conversions

Use `ReloadMeasurements.java` to compare two working trees on the same machine.
It runs outside the Maven reactor and writes only temporary configuration files.
It needs a JDK with the HotSpot thread allocation counters and Java source-file
launch support. The commands below were tested with JDK 18 and Maven 3.9.

## Run from the repository root

This PowerShell example gets the classpath from the Maven test reports so it
uses the same provider dependencies as the tests. Use a fresh build directory
for each revision. If the older revision lacks this benchmark, point the final
command at the same Java file in the newer checkout.

```powershell
mvn -pl providers/temp,providers/yaml,providers/hocon,providers/gson -am test
$classPaths = foreach ($provider in 'temp', 'yaml', 'hocon', 'gson') {
    $report = Get-ChildItem "providers/$provider/target/surefire-reports/TEST-*.xml" | Select-Object -First 1
    $xml = [xml](Get-Content -LiteralPath $report.FullName -Raw)
    $xml.testsuite.properties.property | Where-Object name -eq 'java.class.path' | ForEach-Object value
}
$cp = $classPaths -join [IO.Path]::PathSeparator
java -Xms256m -Xmx384m -cp $cp benchmarks/ReloadMeasurements.java
```

Pass `save` to run only the configured-value cache hit and the JSON, YAML and
HOCON file saves.

```powershell
java -Xms256m -Xmx384m -cp $cp benchmarks/ReloadMeasurements.java save
```

When a provider has no tests in an older checkout, it produces no test report.
Use the newer revision's classpath with the project `target/classes` directories
replaced by their older counterparts and confirm both revisions use the same
dependency versions. In an IDE, run the main class with the four providers
and their dependencies on its classpath.

## Read the results

- Each operation warms up before measurement. Repeat in at least three fresh
  JVMs per revision and compare medians. Keep the heap, JDK and data identical.
- `bytes/op` counts allocations on the calling thread, including temporary
  objects. `ns/op` is sensitive to compilation, filesystem caching and system load.
  Use these numbers to investigate regressions. Avoid timing assertions in CI.
- The adapter entry count should stabilize when looking up equivalent generic
  types. The YAML node counts sample SnakeYAML's long-lived constructor at
  initialization, after parsing strings and after reloading files. This check
  reads a private field specific to the SnakeYAML version in the build. Recheck
  the field when upgrading the dependency.
- Each file save starts from a document with 40 sequences and a marker. The
  unchanged case repeatedly saves the same content. The changed case includes
  setting the marker to one of two alternating, equal-length strings before
  each save. Each provider reloads the file afterward to verify the last write.
- Compare each row with the same row on the other revision. The HOCON
  `saveToString` rows only render to strings. The configured-value hit case uses
  a pre-populated cache and excludes parsing.
