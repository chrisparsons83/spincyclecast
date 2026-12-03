# BowFlex IC Bike SE: BLE services, characteristics and quirks

Research for issue #2 (map: #1). Researched 2026-12-02. To be confirmed on the rider's own bike by the nRF Connect scan in #8.

## Short answer

- The bike advertises as **`ICSE`** and serves **FTMS (`0x1826`)** and **CSC (`0x1816`)**, plus one **proprietary service `3dbe1a79-9315-48cd-8d95-2decc21c2938`** (presumably JRNY). It does **not** serve Cycling Power (`0x1818`) or Heart Rate (`0x180D`).
- All the telemetry the app needs is in **FTMS Indoor Bike Data (`0x2AD2`)**: speed, cadence, distance, **resistance level**, **instantaneous power**, energy and elapsed time. It notifies at about **2 Hz** (every ~500 ms) in a fixed 26-byte frame.
- **Resistance is exposed.** The FTMS Resistance Level field is present and changes during a ride. It looks like the console's 0–100 % value as an integer, but this still needs confirming against the console.
- **Heart rate was not present** in any observed frame (the FTMS HR flag was clear). Nobody has yet tested whether pairing a strap to the console makes it appear. Read HR from the strap directly.
- **Quirk:** in QZ, the bike sent all-zero data while QZ was subscribed to the proprietary service as well. Subscribing only to FTMS/CSC fixed it. QZ also writes to the FTMS Control Point, which blanks the console's metrics ("APP CONNECTED" only). Read-only apps such as Peloton leave the console readouts on. **Plan: subscribe to `0x2AD2` only and never write to the Control Point.**

## Sources and how much to trust them

There is no official BowFlex GATT documentation. The strongest evidence is real GATT dumps and packet captures from owners' bikes, recorded in QZ (qdomyos-zwift) debug logs attached to that project's GitHub issues. The bike side of those logs is primary evidence: they are machine logs of what the bike actually served. The QZ source code shows what an integration that works had to do.

| # | Source | What it gives | Trust |
|---|--------|---------------|-------|
| S1 | BowFlex IC Bike SE / SEi Assembly & Owner's Manual (model 101012 / 80305960), [PDF via Sportsmith](https://assets.sportsmith.com/file/bowflex-bike-ic-se-sei-101012-bike-owners-and-assembly-manual.pdf/5df04d93-48a7-48cd-a5be-f696e69439df.pdf) | Console fields, BT HR receiver, third-party app support, system menu | High (manufacturer) |
| S2 | QZ issue [#2477](https://github.com/cagnulein/qdomyos-zwift/issues/2477) + [debug log](https://github.com/user-attachments/files/16355838/debug-Tue_Jul_23_20_54_46_2024.log) (Android, Pixel 8, Jul 2024) | Advertisement, full GATT table with handles, the zero-data quirk, console blanking | High for GATT layout (machine log) |
| S3 | QZ issue [#3199](https://github.com/cagnulein/qdomyos-zwift/issues/3199) + [debug log](https://github.com/user-attachments/files/18838568/debug-Mon_Feb_17_18_40_32_2025.log) (iOS, Feb 2025) | 1,910 raw `0x2AD2` frames over ~16 min: field layout, rate, value ranges | High for frame format/rate |
| S4 | QZ issue [#3091](https://github.com/cagnulein/qdomyos-zwift/issues/3091) + [log](https://github.com/user-attachments/files/18544215/debug-Fri_Jan_24_16_17_00_2025.log) | A second bike with the same `ICSE` name and advertisement | High |
| S5 | QZ source [`src/devices/ftmsbike/ftmsbike.cpp`](https://github.com/cagnulein/qdomyos-zwift/blob/master/src/devices/ftmsbike/ftmsbike.cpp) (master, read 2026-12-02): `ICSE` detection, subscribe-only-FTMS/CSC rule, `secondsToResetTimer = 15`, auto-resistance disabled | Workarounds that work | Medium-high (maintained code, but not BowFlex's) |
| S6 | QZ issue [#2058](https://github.com/cagnulein/qdomyos-zwift/issues/2058) (Jan 2024): quotes a SmartSpin2k user | "Works as a regular FTMS trainer, but a control request to the FTMS control point locks it up" | Low-medium (second-hand quote) |
| S7 | Bluetooth SIG [Fitness Machine Service v1.0.1](https://files.bluetooth.com/download/ftms_v1-0-1) and GATT Specification Supplement | Indoor Bike Data field definitions and flags | High (the spec) |
| S8 | Bluetooth SIG Assigned Numbers (company IDs). Seen via mirrors (e.g. Wireshark/systemd hwdb), not the SIG page itself | `0x00F4` = Nautilus Inc. | Medium (mirror only) |

## Advertisement

- **Local name: `ICSE`** (exactly 4 characters) on three separate bikes (S2, S3, S4). QZ matches `name == "ICSE"` (S5). Note that the Schwinn IC4 / BowFlex C6 advertise as `IC BIKE…` and go down a different QZ code path. **Confidence: high.**
- **Advertised service UUIDs (Android scan):** `0x1816` (CSC) and `3dbe1a79-9315-48cd-8d95-2decc21c2938`. FTMS `0x1826` is *not* in the Android advertisement (S2, S4). The iOS scan also lists `0x1826` (S3), probably from the scan response. **The app should not filter scans on `0x1826` alone; filter on the name `ICSE` or on CSC/proprietary UUID instead.** **Confidence: medium-high** (Android stacks differ; confirm in #8).
- **Manufacturer data:** company ID 244 = `0x00F4`, which is Nautilus Inc. (BowFlex's former corporate name) (S2, S8). **Confidence: medium.**

## GATT table (from S2, handles as logged)

| Service | Characteristic | Properties seen | Notes |
|---|---|---|---|
| `0x1801` Generic Attribute (1–8) | `0x2A05` Service Changed (indicate), `0x2B2A` DB Hash, `0x2B29` Client Supported Features | | standard |
| `0x1800` Generic Access (9–13) | `0x2A00` Device Name, `0x2A01` Appearance | | |
| `0x180A` Device Information (14–35) | `0x2A26` Firmware Rev, `0x2A28` Software Rev, `0x2A25` Serial, `0x2A29` Manufacturer, `0x2A27` Hardware Rev, `0x2A24` Model Number, `0x2A50` PnP ID | read | values not logged; capture them in #8 |
| **`0x1816` CSC** (36–45) | `0x2A5B` CSC Measurement (notify), `0x2A5C` CSC Feature, `0x2A55` SC Control Point (indicate) | | one frame seen: `03 00 00 00 00 00 00 ab 80 ff ff` (flags `0x03` = wheel + crank revolution data present) |
| **`0x1826` FTMS** (46–63) | `0x2ACC` Fitness Machine Feature, `0x2AD6` Supported Resistance Level Range, **`0x2AD2` Indoor Bike Data (notify)**, `0x2AD9` FM Control Point (indicate), `0x2ADA` FM Status (notify) | | no `0x2AD3` Training Status, no `0x2AD8` Supported Power Range |
| **`3dbe1a79-9315-48cd-8d95-2decc21c2938`** proprietary (64–84) | `ff4658db-6c9a-49fd-b717-0eb093a08a10` (notify), `63397400-c091-4963-9796-13f3cd4bf628` (notify), `2fd7b7d0-e138-4e8f-a4ff-fdf1696f1ca8` (notify), `d8b01138-ed1e-4f9b-a3fe-41d716a8fa61` (notify), `43aea2f2-b7a5-46af-b50b-7de3c24aed13`, `54a8e920-d061-43b6-9f9b-10ced5c90126` | | undocumented; probably the JRNY protocol. Two carry a custom descriptor `a449b3b4-486a-4ee2-aa87-982bf4b6b773` |

**Not present:** Cycling Power `0x1818`, Heart Rate `0x180D`, Battery. **Confidence: high** for this firmware. Firmware updates could change it, so record the firmware revision in #8.

## FTMS Indoor Bike Data (`0x2AD2`) frame

Every one of the 1,910 frames in S3 is 26 bytes with flags `0x09FE`. Decoding follows the FTMS spec (S7): bit 0 = 0 means Instantaneous Speed is present. Bits 1–8 and bit 11 are set. Bit 9 (heart rate), bit 10 (MET) and bit 12 (remaining time) are clear.

| Offset | Size | Field (FTMS) | Encoding | Example `fe09 2f05 0b04 8400 6d00 b90100 0c00 1400 0f00 0200 5500 01 9900` |
|---|---|---|---|---|
| 0 | u16 | Flags | `0x09FE` | |
| 2 | u16 | Instantaneous Speed | 0.01 km/h | 13.27 km/h |
| 4 | u16 | Average Speed | 0.01 km/h | 10.35 km/h |
| 6 | u16 | **Instantaneous Cadence** | 0.5 rpm | 66 rpm |
| 8 | u16 | Average Cadence | 0.5 rpm | 54.5 rpm |
| 10 | u24 | Total Distance | m | 441 m |
| 13 | s16 | **Resistance Level** | unitless | 12 |
| 15 | s16 | **Instantaneous Power** | W | 20 W |
| 17 | s16 | Average Power | W | 15 W |
| 19 | u16 | Total Energy | kcal | 2 |
| 21 | u16 | Energy per Hour | kcal/h | 85 |
| 23 | u8 | Energy per Minute | kcal/min | 1 |
| 24 | u16 | Elapsed Time | s | 153 s |

- **Rate:** median interval 509 ms (p10 478, p90 539) → **about 2 Hz** (S3). For 1 Hz storage, keep the latest value each second. **Confidence: high.**
- **Ranges seen in S3:** cadence 0–86 rpm, resistance 4–21, power 0–25 W, speed up to 14.9 km/h. The power is suspiciously low. The QZ maintainer called the values "funny", but the rider said **Zwift showed the same power** and that Zwift/JRNY metrics matched the console. So low power is the bike's reading, not QZ's decoding. Whether the bike's power is *accurate* is not established. One Wahoo support note about the related C6 also questioned its power accuracy. **Confidence: medium.** Calorie estimates built on watts depend on this, so sanity-check watts in #8 (e.g. 80–90 rpm at mid resistance should be roughly 100–200 W on a typical spin bike).
- **Resistance scaling:** in FTMS 1.0.1 the field is unitless sint16 (S7). Secondary readers of the GSS disagree on whether it has 0.1 resolution. The observed integers (4–25) and the console's 0–100 % in steps of 1 (S1) suggest **the value is the console % directly**, but nobody has checked this side by side. **Confidence: medium.** #8 should note the console % next to the hex at several knob positions. Also read `0x2AD6` (Supported Resistance Range) to see the declared min/max/increment.
- **Heart rate:** flag bit 9 was clear in every frame. The S3 rider wore a watch, not a strap paired to the bike. The manual says the console has a Bluetooth HR receiver with "Auto Connect HR" on by default (S1), but no source shows a console-paired strap's HR appearing in FTMS. **Confidence: high that it's absent without a console strap; unknown with one.**
- **Elapsed time:** the bike counts its own workout time. QZ treats more than 15 s without `0x2AD2` as a reset (`secondsToResetTimer = 15`, S5). The console ends a paused workout after 5 min and sleeps after ~5 min idle (S1).

## Known quirks

1. **Subscribing to the proprietary service blocks FTMS data.** In S2, QZ subscribed to notifications on every service, including all four proprietary characteristics. The bike connected but sent zeros. The fix (enabling QZ's "Hammer Racer" option, later hard-coded for `ICSE`) was to **subscribe only to FTMS (and CSC)**. QZ's code says so directly: *"ICSE bike wants to be subscribed only to FTMS and CSC services in order to send metrics"* (S5). The exact trigger may instead have been the Control Point handshake, but the safe choice is the same. **Confidence: medium-high.**
2. **Writing to the FTMS Control Point blanks the console.** With QZ (which sends Request Control + Reset) the console showed only "APP CONNECTED" and no metrics. With Peloton (read-only) cadence and resistance stayed on the console (S2 thread, S4 thread). A SmartSpin2k user reported that a control-point request "locks up" power/cadence (S6). The resistance is a manual magnetic knob, so there is nothing to control anyway (S1). **For this app: never write `0x2AD9`.** Subscribing to its indications is also unnecessary. **Confidence: medium-high.**
3. **Dropped connections.** One iOS user saw QZ disconnect every 8–15 min while JRNY and Zwift stayed connected for 20+ min. A clean reinstall with FTMS-only subscription fixed it (S3). This is probably the same root cause as quirk 1. **Confidence: low-medium.**
4. **Number of connections.** No source shows the SE accepting two centrals at once. The console has a "Disconnect Bluetooth" menu item (S1). Assume **one central at a time**: close JRNY/Zwift. That matches the map's "no BLE coexistence" note. **Confidence: low (not tested).**
5. **Pairing/bonding:** no source mentions bonding or a PIN. QZ connects without pairing. **Confidence: medium.**
6. **The console itself does not show watts.** The manual lists Time, Calories, Distance, RPM, Resistance (0–100 %), Speed, Burn Rate and HR. It does not list watts (S1). Watts are only available over BLE.

## Implications for the app (input to #11)

- Find the bike by the name `ICSE`. Connect, discover services, subscribe to **`0x2AD2` only**, and parse the 26-byte frame by flags, not fixed offsets. Never write to the Control Point.
- Resistance can be **read** (cue-and-verify is possible). It does not need to be estimated.
- HR: connect to the strap directly (`0x180D`). The bike does not re-broadcast HR in the observed data.
- Per-second samples: downsample the 2 Hz stream to 1 Hz.

## Open questions for the nRF Connect scan (#8)

1. Advertised name and UUIDs on *this* bike as seen on Android (is `0x1826` in the advertisement?), plus the manufacturer data bytes.
2. Device Information values (`0x2A24` model, `0x2A26` firmware, `0x2A28` software), and the console's System Menu firmware/BLE versions.
3. Read `0x2ACC` (feature bits: is HR or power declared?) and `0x2AD6` (resistance min/max/increment).
4. Does `0x2AD2` stream with *only* its CCCD enabled (nothing else subscribed)? Check the frame length and flags (`0x09FE`?) and the rate (~2 Hz?).
5. Console resistance % next to the decoded Resistance Level at three or more knob positions, to settle the scaling.
6. Watts at a steady effort (e.g. 85 rpm at 30/50/70 %), to check whether power is plausible.
7. With an HR strap paired to the console, does `0x2AD2` flag bit 9 turn on? Can the strap connect to the phone at the same time?
8. Does subscribing to the proprietary characteristics stop the FTMS data, and does the console's metric display change?
9. While nRF Connect is connected, can a second central (e.g. JRNY) also connect?
