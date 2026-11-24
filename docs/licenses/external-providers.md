# External provider dependency notices

The native provider work uses the following pinned libraries. The application remains GPL-3.0; each dependency keeps its own license.

| Dependency | Version | License | Source |
|---|---|---|---|
| kotpass | 0.10.0 | MIT | https://github.com/keemobile/kotpass |
| kotlin-xml-builder | 1.9.1 | Apache-2.0 | https://github.com/redundent/kotlin-xml-builder |
| OkHttp | 4.12.0 | Apache-2.0 | https://github.com/square/okhttp |
| Okio JVM | 3.9.0 | Apache-2.0 | https://github.com/square/okio |

The declared dependency coordinates and kotpass/XML builder/OkHttp licenses were checked against the pinned Gradle POMs. OkHttp also includes its public-suffix data notice within its original dependency JAR. Keep upstream notices and the applicable MIT or Apache-2.0 license when redistributing these libraries. This task builds a local distribution; it does not publish an installer or a release.
