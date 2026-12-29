# Google Play

Nothing secret is in this repo. The upload key and its password live outside it, on the build PC.

## Once

1. **Upload key.** A `.properties` file outside the repo holds `storeFile`, `storePassword`, `keyAlias` and `keyPassword`. Keep a backup of it and of the key
   file. Certificate SHA-256: `DA:C6:AA:12:E2:09:D0:CC:17:CA:02:14:4E:88:D4:EB:B4:35:9A:41:26:E1:18:27:AD:4D:C0:FC:09:78:13:94`.
   Google Play holds the key that signs what people install. The upload key only proves who sent a build.
2. **Privacy policy.** It is at https://tinybench.tools/privacy/android/, from `src/app-privacy/android.md` in the TinyBench.Tools repository. `store/privacy.md` holds the same text: change both, and the date there. Check that the page opens before a submission.
3. **Play Console, by hand:** create the app with what `app` in `store/listing.json` says. The first upload fixes the package name for good. Then fill in the
   forms from `appContent`, and the listing in each language.

## Each build

```powershell
powershell -File scripts\check.ps1 -Release
powershell -File scripts\bundle.ps1 -Key <file.properties>
```

The build number is the number of commits. Google Play refuses one that isn't higher than the last, so set `-Number` for the same commit again.

All five languages are in every download. Google Play would otherwise leave out those a phone doesn't use, and the app can't go online to get them later.

## Pictures

```powershell
powershell -File scripts\store-shots.ps1 -To <folder>\raw -On <emulator>,<emulator>
powershell -File scripts\make-store.ps1 -Shots <folder>\raw -To <folder>
```

They are kept outside the repo. The people, papers and photos in them are made up in `store/StoreShots.kt`.

## Tracks

1. **Internal testing** can start before the listing is finished. It takes email addresses, not a group.
2. **Closed testing** takes the group in `store/listing.json`, and Google reviews it first. A new personal developer account needs 12 testers for 14 days in a
   row before it can ask for production.
3. **Production** is the owner's decision.

An app from Google Play is signed differently from one that `scripts/release.ps1` made. A phone that has one can't update to the other: its owner has to
uninstall it first, which deletes what the app kept.
