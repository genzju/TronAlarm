# Third-Party Notices & Attributions

TronAlarm (`io.github.genzju.tronalarm`) is an independent third-party open-source utility and is **not affiliated with, endorsed by, or officially connected to Zhejiang University or any official learning platform**.

---

## 1. Open-Source Libraries (Runtime Dependencies)

The following libraries are bundled into the Android application binary:

| Library | Group / Artifact | License |
| :--- | :--- | :--- |
| AndroidX Core / Activity / Lifecycle / Jetpack Compose / Material 3 / Material Icons | `androidx.*` | Apache License 2.0 |
| Kotlin Standard Library & Kotlinx Coroutines | `org.jetbrains.kotlin:*`, `org.jetbrains.kotlinx:kotlinx-coroutines-android` | Apache License 2.0 |
| OkHttp | `com.squareup.okhttp3:okhttp` | Apache License 2.0 |
| Gson | `com.google.code.gson:gson` | Apache License 2.0 |
| ZXing Core | `com.google.zxing:core` | Apache License 2.0 |
| JUnit 4 (Unit Testing Only) | `junit:junit` | Eclipse Public License 1.0 |

Full text of the Apache License 2.0: https://www.apache.org/licenses/LICENSE-2.0

---

## 2. Commercial / Third-Party SDKs

- **AMap Android 3D Map SDK (`com.amap.api:3dmap-location-search`)**
  - Provided by AutoNavi Software Co., Ltd. (高德软件有限公司) under the AMap Open Platform Terms of Service.
  - Used strictly for rendering interactive map tiles inside the coordinate picker dialog after explicit user privacy consent.
  - Privacy Policy: https://lbs.amap.com/pages/privacy/

---

## 3. Geographic Data & Open-Source Ecosystem Acknowledgements

- **Campus Reference Coordinates**: Building reference coordinates were verified against public geographic data from **OpenStreetMap** (`© OpenStreetMap contributors`, ODbL 1.0: https://www.openstreetmap.org/copyright).
- **Protocol & Ecosystem References**:
  - `5dbwat4/login-ZJU` — ZJU CAS redirect & session handling protocol reference
  - `5dbwat4/ZJU-live-better` — Course rollcall API & campus coordinate ecosystem reference
  - `Celechron/Celechron` — Undergraduate/graduate timetable API protocol reference
  - `mrhaoxx/qrelay` — Real-time QR code web relay ecosystem (users may configure their own self-hosted HTTPS `qrelay` instance inside the app)
