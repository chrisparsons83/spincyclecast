# Ride Companion

A personal companion for riding the BowFlex IC Bike SE: it reads live telemetry, runs the workout, and shows video plus telemetry on the TV while the rider controls everything from a phone.

## Devices & screens

**Ride Hub**:
The rider's Android phone during a ride: the one device that reads the bike and heart-rate strap, runs the workout, and controls the TV.
_Avoid_: controller, main app, phone app (when the role is meant)

**TV Companion**:
The small app on the bike TV's Google TV device that receives telemetry from the Ride Hub and draws the Telemetry Overlay; it does not play video.
_Avoid_: receiver, TV app, Cast receiver

**Telemetry Overlay**:
The strip of live ride numbers drawn on top of the TV's full-screen video, shown or hidden on demand from the Ride Hub.
_Avoid_: sidebar, HUD, panel

**Ride Screen**:
The live telemetry view on the Ride Hub, present for every ride whether or not the Telemetry Overlay is showing.
_Avoid_: dashboard, phone overlay

## Video

**Ride Queue**:
The ordered set of YouTube videos chosen before a ride to play on the TV for its duration.
_Avoid_: playlist (except for the YouTube playlist that carries it), lineup

## Telemetry

**HR Strap**:
The rider's chest heart-rate monitor, connected directly to the Ride Hub and never to the bike's console.
_Avoid_: HR monitor (when the bike console's HR pairing is meant), sensor

**Sample**:
One second of recorded ride telemetry: the latest watts, cadence, resistance and heart rate, each left empty when no fresh value was received.
_Avoid_: reading, data point, tick

**Telemetry Source**:
Where a ride's live telemetry comes from: the bike and HR Strap, a simulated ride, or a replay of a recorded ride.
_Avoid_: mock, feed, provider
