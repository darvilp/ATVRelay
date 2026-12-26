# Dependencies and source access

[Source downloads, pinned native library versions, build flags and license texts](protocol/src/main/assets/licenses/SOURCES.md) accompany the apps in the repository and inside both APKs under `assets/licenses`. The TV bundles the native player. The Android runtime inventories for [TV](protocol/src/main/assets/licenses/tv.tsv) and [phone](protocol/src/main/assets/licenses/phone.tsv) identify the original AAR and JAR artifacts. Test media is generated separately. No competing app code or streaming content is bundled.

Select the corresponding source tag on GitHub to build a published version. The [build guide](README.md#build-and-test) covers both apps. Release notes link to the matching source and third-party downloads. For the earlier 0.1.0-dev and 0.1.1-dev builds use their own Git tags and the same native player sources. Those APKs predate embedded notices.

## Maintaining the inventory

Run the following from the project root. CI checks the release runtime inputs against the inventories. After a deliberate dependency change, review updated licenses and source availability, run the same command with `-PwriteInventory`, and commit the reviewed changes together.

~~~sh
./gradlew -I tools/inventory.gradle :phone:runtimeInventory :tv:runtimeInventory
~~~

Keep corresponding source available for every distributed version. If any upstream URL moves, supply an equivalent working source download alongside the affected release. Never include signing keys or credentials.
