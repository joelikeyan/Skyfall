// Modified for Skyfall 0.6.0. Original code from Buddy 3.1.1 (Apache-2.0).
package app.buddy.assistant;

/** Single source of the app version; read by build.sh and app/build.gradle.kts. */
final class BuildInfo {
    static final String VERSION = "0.6.1";
    static final int VERSION_CODE = 8;

    private BuildInfo() {
    }
}
