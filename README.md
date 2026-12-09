# FareWise

**Know what a ride really pays before you accept it.**

FareWise is an Android app for two-wheeler ride-hailing drivers in India. When an order appears in Rapido Captain, it reads the offer on screen and shows, in a small corner card: **net profit** after petrol and wear, **total time** including pickup, and a **Worthy / Normal / Not worthy** verdict.

| Home | Order card (sample data) |
|---|---|
| <img src="docs/screenshots/home.png" width="320"> | <img src="docs/screenshots/order-overlay.png" width="320"> |

| Daily target | Speedometer |
|---|---|
| <img src="docs/screenshots/today-target.png" width="320"> | <img src="docs/screenshots/ride-speedometer.png" width="320"> |

## The problem

A ride-hailing app shows the fare. It does not show what the driver keeps once the unpaid pickup distance, petrol, wear and time are counted. FareWise does that arithmetic in the few seconds the driver has to decide.

## Features

- **Live offer analysis**: an accessibility service limited to Rapido Captain reads up to three orders at once and handles add-on fares such as `₹47 + ₹13`.
- **Target mode**: set a daily target and working hours; orders are coloured by whether they keep you on pace. You can also type in rides and money earned outside the app, and they count toward the target.
- **Where to be, and when**: hour-by-hour demand bars for a weekday and, using your live location, which nearby areas were busy (data typed in from the ride app's Demand Planner, one weekday so far).
- **Automatic ride log**: detects an accepted ride and adds it to today's earnings, with undo.
- **Self-learning**: adjusts the Worthy / Not worthy bands from the orders you take and skip, and learns hourly traffic speed from printed pickup times.
- **Ride meter**: GPS speedometer, trip distance, odometer and a speed-based fuel estimate.
- **Offline voice**: "FareWise" wake word using Vosk, on the device.
- **Voice phone control** (optional, off by default): open apps, go back, scroll, tap and type by voice, with spoken confirmation for risky actions.
- **Vehicle lookup** by name (Wikipedia and Wikimedia Commons), route time (Google Routes with your own key, or an OpenStreetMap demo), and 14 interface languages.

## How the numbers work

```
net profit = fare + bonus - platform fee - energy cost - wear - extra
```

Energy cost comes from the vehicle's mileage and the fuel price over pickup plus trip distance. The same ride is also expressed per kilometre and per hour.

## Architecture

```
engine/   Pure Kotlin (JVM). Economics, offer parser, verdicts, target mode,
          accept tracking, learning, voice-command parser and safety rules.
app/      Android (Jetpack Compose). Services, overlay, storage, UI.
```

Decision logic lives in `engine`, which has no Android dependency and is covered by 91 unit tests.

| Piece | Role |
|---|---|
| `OfferParser` | Turns on-screen text into fare, distances and minutes; stays silent when unsure |
| `AcceptTracker` | State machine that decides whether an offer was actually taken |
| `Learner`, `TrafficLearner` | Percentile-based bands and per-hour speed averages |
| `CommandParser`, `Guard` | Voice commands and what needs a "yes" or is blocked |

**Stack:** Kotlin, Jetpack Compose, AccessibilityService, foreground services, Vosk speech recognition, Gradle.

## Privacy and safety

- Ride data, learned values and location stay on the phone. The network is used only for vehicle lookup, address lookup and routing.
- The offer reader is read-only: it never taps, accepts or declines.
- Phone control acts only on spoken commands, never on text it reads. Payments, sending, deleting and banking or settings screens need a spoken "yes". It does not type into password, PIN or OTP fields. The risk word list is a heuristic and can miss cases.

## Build

Requirements: JDK 17, Android SDK 35, a device on Android 8.0 or later.

```powershell
./scripts/get-model.ps1
```

```powershell
./gradlew :engine:test :app:assembleDebug
```

On the phone, enable FareWise under Accessibility. Some manufacturers also need "Allow restricted settings", autostart and no battery restrictions.

Optional: granting `WRITE_SECURE_SETTINGS` once over `adb` lets the app re-bind its own accessibility service after the system kills it.

## Status and limitations

A working prototype, tested on one phone. Not yet validated:

- The parser has been checked against one real order-screen layout. Rapido can change its screens at any time.
- Automatic ride logging has not been confirmed on a real accepted ride.
- Voice commands and phone control have unit tests for parsing and safety rules but have not been tested end to end on a device.
- Demand data covers one weekday (Wednesday) and one neighbourhood, read by eye from the planner's hexagon map. The planner only shows today's weekday, so other days need to be read on those days.
- Fuel consumption is an estimate from an assumed speed-efficiency curve, not a measurement.
- Translations have not been reviewed by native speakers.

## Disclaimer

An independent project, not affiliated with or endorsed by Rapido. Reading another app's screen may be restricted by that platform's terms or by app-store policy; check before using it. Do not interact with your phone while riding.

## Author

**Shubham Mittal**

## License

[MIT](LICENSE). Uses [Vosk](https://alphacephei.com/vosk/) (Apache 2.0), OpenStreetMap-based routing and Wikimedia content under their own terms.
