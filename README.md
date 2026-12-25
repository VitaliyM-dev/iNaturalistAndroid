# iNaturalistAndroid Mod

An **unofficial**, personal modification of the open-source [iNaturalist Android app](https://github.com/inaturalist/iNaturalistAndroid). It adds extra Explore filters, shows observation fields (like DNA barcodes) on observation pages, and adds map tools such as tap-and-hold coordinates and elevation.

> **Not affiliated with or supported by iNaturalist.** Please don't contact iNaturalist support about problems with this mod. For the official app, see [iNaturalist on Google Play](https://play.google.com/store/apps/details?id=org.inaturalist.android).

The mod installs **next to** the official app (package name `org.inaturalist.android.mod`, shown as "iNaturalist mod" with a black bird icon), so you can keep both.

## What's different from the official app

### Explore filters
- **Editable search URL** at the top of the filters screen. You can copy it, or edit it by hand to add any [search URL parameter](https://forum.inaturalist.org/t/how-to-use-inaturalists-search-urls-wiki/63). Parameters without their own filter are kept and still applied.
- **Not identified by user** (`without_ident_user_id`) and **Identified by user** (`ident_user_id`)
- **Has an ID of any of these taxa** (`ident_taxon_id`) and **Has IDs of all of these taxa** (`ident_taxon_id_exclusive`). Pick one or more taxa for each.
- **Exclude taxa** (`without_taxon_id`). Pick one or more taxa to leave out.
- **Highest rank / Lowest rank** (`hrank` / `lrank`)
- **Geoprivacy** and **Taxon geoprivacy** (open, obscured, private, or obscured or private)
- **Coordinate precision limit** in meters (`acc_below_or_unknown`)
- **Created with app** (iNaturalist Android, iNaturalist iOS, Seek or iNaturalist Next)

All of these show in the filter summary bar on the Explore screen, and **Reset filters** clears them.

### Observation pages
- **Observation Fields** section at the bottom, like on the website (for example *DNA Barcode ITS*):
  - DNA sequences are shown in a fixed-width font and collapsed; tap to expand.
  - Taxon values open the taxon, and field names open the field's page on the website.
  - Long-press a value to copy it.
- The **full observed date and time** is always shown, including on obscured observations. Comments and identifications there show their real dates too, not just the month.
- An **Open with…** button opens the observation in the official iNaturalist app or in a browser.

### Maps and location
- **Tap and hold the map** (Explore map and the observation location screen) to show a popup with the coordinates and **elevation** of that point. Drag the popup to move the point, and tap a line to copy the coordinates or the elevation.
- The observation location screen shows the elevation when the location is public.
- Elevation comes from the free [AWS Terrain Tiles](https://registry.opendata.aws/terrain-tiles/) data set.

### Calendar and Favorites tabs
Both are on user profiles and on My Observations, next to the Identifications tab:
- **Calendar** shows on which days of a year the user observed something, like the website's calendar page. Days with more observations are darker green. Use the arrows or tap the year to change it, and tap a day to see its observations in Explore.
- **Favorites** shows the observations the user has faved, latest first. The iNaturalist API doesn't offer this list, so the app reads it from the user's public favorites page on the website.

### My Observations
- A green **RG** badge marks research-grade observations, in both grid and list view.
- The Observations tab opens in **grid view** by default. The grid/list button in the top bar still switches between them.

## Signing in

The mod signs in with your iNaturalist **username (or email) and password**. **Sign in with Google doesn't work**, because iNaturalist only allows that for its own partner apps. If you normally use Google, set a password once with **Forgot your password?** on [iNaturalist.org](https://www.inaturalist.org/users/sign_in). Google sign-in keeps working in the official app and on the website.

## Building it yourself

1. Install the latest [Android Studio](https://developer.android.com/studio).
2. Get the code: in Android Studio, use **File → New → Project from Version Control** with this repository's URL. That lets you pull later updates with **Git → Pull**.
3. Copy `iNaturalist/src/main/res/values/config.example.xml` to `config.xml` in the same folder, and fill in:
   - `oauth_client_id` / `oauth_client_secret`: create an application at [inaturalist.org/oauth/applications](https://www.inaturalist.org/oauth/applications). This needs approval from iNaturalist.
   - `gmaps2_api_key`: a Google Cloud API key with **Maps SDK for Android**, **Places API** and **Time Zone API** enabled. You can restrict it to package `org.inaturalist.android.mod` and your signing SHA-1, which **Gradle → signingReport** shows.
   - `jwt_anonymous_api_secret`: only iNaturalist has the real value, so put any non-empty text here.
   - `inat_support_email_address`, `inat_help_url`, `inat_network_info_url`: your own email or links. These are required for the build.
   - The Facebook and Amplitude keys aren't used and can stay commented out.
4. Copy `iNaturalist/google-services.example.json` to `google-services.json`. Its package name must be `org.inaturalist.android.mod`.
5. Install the [Android NDK](https://developer.android.com/ndk/downloads/index.html) and make sure the `ANDROID_NDK_HOME` environment variable points to it. On a Mac, make sure the variable reaches Android Studio's Gradle: https://stackoverflow.com/a/30128305/1233767
6. **Sync Project with Gradle Files**, then **Run ▶**.

`config.xml` and `google-services.json` are excluded from git, so your keys aren't uploaded.

## Credits and license

Based on [inaturalist/iNaturalistAndroid](https://github.com/inaturalist/iNaturalistAndroid) by the iNaturalist team, released under the MIT License. See [LICENSE](LICENSE). iNaturalist and the iNaturalist logo belong to iNaturalist, and this mod uses them only to describe what it's based on.
