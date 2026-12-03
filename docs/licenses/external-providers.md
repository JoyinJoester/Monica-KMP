# External provider dependency notices

The native provider work uses the following pinned libraries. The application remains GPL-3.0; each dependency keeps its own license.

| Dependency | Version | License | Source |
|---|---|---|---|
| kotpass | 0.13.0 | MIT | https://github.com/keemobile/kotpass |
| kotlin-xml-builder | bundled in Kotpass 0.13.0 | Apache-2.0 | https://github.com/redundent/kotlin-xml-builder |
| OkHttp | 5.5.1 | Apache-2.0 | https://github.com/square/okhttp |
| Okio JVM | 3.18.2 | Apache-2.0 | https://github.com/square/okio |

The declared dependency coordinates and upstream Kotpass/XML builder/OkHttp licenses are retained. Kotpass 0.13.0 bundles XML builder and Commons classes directly; the project does not package a second XML-builder JAR. OkHttp also includes its public-suffix data notice within its original dependency JAR. Keep upstream notices and the applicable MIT or Apache-2.0 license when redistributing these libraries. This task builds a local distribution; it does not publish an installer or a release.
