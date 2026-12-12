# Running a focused test

Run tests from the repository root using `./gradlew`. The checked-in wrapper selects Gradle 8.9. Use Java 17 as the Gradle host and make a Java 8 toolchain available for the generated Java projects. Settings load the XApi 0.5.1 settings plugin from the configured `xapiRepo`, which defaults to `../xapi/repo`. [Wrapper distribution](../gradle/wrapper/gradle-wrapper.properties) · [Settings](../settings.gradle)

## Start the wrapper

```sh
./gradlew --version
```

If Java reports `ClassNotFoundException: org.gradle.wrapper.GradleWrapperMain`, check the wrapper JAR with `git lfs ls-files -l --include=gradle/wrapper/gradle-wrapper.jar`. A minus sign after the object ID indicates a pointer in the worktree. Run `git lfs checkout gradle/wrapper/gradle-wrapper.jar` if the object is cached. Otherwise fetch it with `git lfs pull --include="gradle/wrapper/gradle-wrapper.jar"`. Retry the version command before diagnosing project dependencies.

## Choose a test

Each command selects one Spock specification. Choose the row that exercises the behavior you changed.

| Change | Focused command |
| --- | --- |
| Browser filtering, selection or paging | `./gradlew :components-browser:test --tests net.wti.ui.components.browser.EntityBrowserModelSpec` |
| Keyboard focus and traversal | `./gradlew :wti-ui-controls:test --tests net.wti.ui.controls.focus.KeyboardFocusScopeSpec` |
| Logical-day boundaries and rollover | `./gradlew :wti-ui-implTime:test --tests net.wti.time.impl.DayIndexServiceSpec` |
| Missing-only seeding through the JVM entry point | `./gradlew :model-jreQuest:test --tests net.wti.quest.model.jre.QuestDefinitionSeedMainSpec` |
| Installed seed script, runtime flags or distribution layout | `./gradlew :model-jreQuest:test --tests net.wti.quest.model.jre.QuestSeedDistributionSpec` |

The browser model runs without Scene2D. The focus spec drives a Stage with headless fixtures. For rendering that needs OpenGL, use the existing desktop harness on a machine with a display. [Desktop harness](../test-tools/src/desktop/java/net/wti/ui/test/desktop/GdxDesktopTestHarness.java)

Both `:model-jreQuest:test` commands also prepare the installed distribution. Its test wiring requests Java 8, 17 and 21 launchers. If the Java 21 row fails to find its launcher, compare the generated project's `quest.seed.java` properties with the source fragment and regenerate from that fragment in the build checkout. The distribution spec launches the installed script with each runtime and checks the repeat seed against an isolated fixture. [Seed task wiring](../model/src/jreQuest/gradle/body.end) · [Launcher guide](../model/src/jreQuest/README.md)

## Read the result

Look for the selected class in the owning module's `build/test-results/test/TEST-*.xml` and check the case, failure, error and skip counts. Gradle marks reused outputs `UP-TO-DATE` or `FROM-CACHE`. If the task says `NO-SOURCE` or the class is missing, check the generated project's `test.groovy.srcDir` against the spec's package and source root. The source-owned root Gradle fragment configures JUnit Platform. [Module lookup](ARCHITECTURE.md) · [Test task configuration](../src/main/gradle/body)
