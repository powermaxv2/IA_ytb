# The Google Play edition only. The downloader and the YouTube player are cut out (core/Edition.kt) and their libraries are
# not there: R8 is told not to look for them. ci/check-play-edition.sh checks that nothing calls them.
-dontwarn com.yausername.**
-dontwarn androidx.media3.**
