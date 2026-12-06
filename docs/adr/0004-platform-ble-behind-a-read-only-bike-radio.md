# The bike is read through the platform BLE API, behind a read-only bike radio

ADR 0002 listed Nordic's Kotlin-BLE-Library for BLE. The Ride Hub's needs from the bike turned out to be small: find a device named `ICSE`, connect, see whether FTMS is served, turn on notifications for one characteristic (`0x2AD2`), and notice when the link drops. The platform `BluetoothGatt` API covers all of that in one small adapter, `AndroidBikeRadio`. Nordic's library is in Beta and part-way through a v2 rewrite, so taking it on meant an API still moving for no capability the bike needs. The adapter sits behind a **bike radio** interface that can only scan, connect and hear Indoor Bike Data. It has no write operation at all, so the rule never to write to the FTMS Control Point, the proprietary service or CSC holds by construction and doesn't depend on every caller remembering it. Tests drive the connection logic (remembering the bike, reconnecting, proprietary-only mode, forgetting) through a fake radio.

## Considered Options

- **Nordic Kotlin-BLE-Library, as ADR 0002 planned:** coroutine-friendly, but a Beta API under rewrite, and it would still need a read-only wrapper to make the no-writes rule structural.
- **Platform API called directly from the connection logic:** less code, but the connection logic could then not be tested without a phone and the bike.

## Consequences

- The one write the adapter makes is the Client Characteristic Configuration descriptor of Indoor Bike Data. That is how BLE turns on notifications, and it is not a write to the bike's control or proprietary characteristics.
- The adapter asks for a 517-byte MTU, because the bike's 26-byte frame doesn't fit the default 23-byte MTU. The parser also keeps the fields that arrive whole in a frame that was cut short.
- The HR Strap follows the same pattern with its own narrow radio, `StrapRadio` (`AndroidStrapRadio`): it scans by the Heart Rate service (`0x180D`), subscribes to Heart Rate Measurement (`0x2A37`) and reads the Battery Level (`0x2A19`) once, and has no write operation either. Its one write is again the notification descriptor. The strap is optional, so its connection never gates a ride. Nordic's library can still be adopted later behind the same interfaces if the platform API proves unreliable on the Pixel.
