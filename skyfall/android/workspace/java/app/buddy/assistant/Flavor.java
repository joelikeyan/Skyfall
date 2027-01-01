// Modified for Skyfall 0.6.0. Original code from Buddy 3.1.1 (Apache-2.0).
package app.buddy.assistant;

/** The F-Droid build: F-Droid builds, signs and updates it, so it has no self-updater. */
final class Flavor {
    static final boolean FDROID = true;
    /** Where this build comes from, for a bug report (CheckActivity). */
    static final String STORE = "Skyfall local build";

    private Flavor() {
    }
}
