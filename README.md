# ETA

**Know exactly when to leave.** ETA tells you when to head out for your next plan, based on where you are, how you're getting there, and how long the trip really takes, and lets friends see the plans you choose to share.

CS 4720 Fall 2026 final project · Emma (solo) · Kotlin, Jetpack Compose, Firebase, Google Maps Platform
Project page: https://mayoeh.github.io/ETA/

## Features

| Screen | What you can do |
| --- | --- |
| Login | Email/password sign in or create account (Firebase Auth), password reset, **Continue with Google** |
| Before you start | Shown once after an account's first sign-in: explains and asks for location and Google Calendar access (physical activity is asked later, when you first record or navigate) |
| Today | Today's plans from Firestore, a countdown to when you should leave (GPS + Routes API), **I'm leaving** → pick a route → turn-by-turn |
| Calendar | Week view (blocks sized by start/end time) and month view; add or open plans; your **Google Calendar** events appear alongside (marked G), tap one to make it a plan |
| Add from calendar | Your Google Calendar events for the next 2 weeks; tap one to open New plan filled in with its name, day, times and a search for its location, then finish the details (falls back to the phone's calendars if Google Calendar isn't connected) |
| Edit plan | Name, category, destination (Places search or map pin), leaving from (my location, a saved place, or another place), start/end time, buffer, one-time date or repeat days with start/end dates, walk/bike/bus, route choice, share with the friends you pick, live travel-time preview, delete |
| Route | Map of the route; navigation mode follows you with turn-by-turn directions, progress along the path, steps this trip, Share ETA, change route, save route |
| Record a route | Record a walk with GPS and the step counter, then save it as a route |
| Routes | Your saved and recorded routes on a map; share a route with chosen friends; delete |
| Friends | **Friends** page: add someone by their exact email (no suggestions, for privacy), send/accept/decline requests, friends list. **Shared with me** page: plans and routes friends shared with you, live; open a route's map or save it to your Routes |
| Settings | Default travel mode, arrive-early buffer, walking pace (learned from steps), saved places (Home, Work…), **Privacy & permissions** (status, reason and controls for location, physical activity and Google Calendar), demo walk switch, sign out |

### Required features

- **Firebase Auth** login screen (email/password, plus Google sign-in).
- **8+ screens** with real interactions.
- **Cloud Firestore** for plans, saved routes, profiles, friend requests, friendships and shares, protected by `firestore.rules` (not test mode).
- **Other users' data:** find other users by email, send and answer requests, and see the plans and routes friends share with you (live).
- **Survives interruption:** screen state lives in ViewModels / `SavedStateHandle` / `rememberSaveable`.

### Optional XP features (proposed at Show & Tell 1)

| Feature | XP | Where |
| --- | --- | --- |
| Meaningful GPS | 25 | Leave-by countdown, route maps, live progress, route recording (`LocationRepository`, `RouteScreen`) |
| Step count | 25 | Steps while recording and navigating; recorded walks teach your pace and stride, which replace Google's average walking time in every walking ETA (`StepCounter`, `SettingsRepository.learnWalk`, `personalized()`) |
| External API: Google Maps Platform **Routes API** | 20 | Distance, time, path and turn-by-turn steps (`RoutesApi`) |
| 3+ DataStore settings | 15 | Travel mode, buffer, use-my-pace, saved places, demo switch (`SettingsRepository`) |
| Share into other apps | 15 | Share ETA from the Route screen (`shareText`) |
| Google sign-in | 10 | Credential Manager + Firebase (`LoginViewModel.signInWithGoogle`) |

## Setup

1. **Firebase:** create a project and add an Android app with package **`edu.cs4720.eta`** (the app ID; the code's package is `edu.virginia.cs4720.eta`). Add your debug SHA-1 (`./gradlew signingReport`).
2. **Authentication:** enable **Email/Password** and **Google**. After enabling Google, download a fresh `google-services.json` into `app/`.
3. **Firestore:** create the database in production mode and publish `firestore.rules` (Firestore → Rules → Publish).
4. **Google Cloud (same project):** attach billing, enable **Maps SDK for Android**, **Routes API**, **Places API (New)** and **Google Calendar API**, and create an API key restricted to the Android app and the first three. The Calendar API uses your Google sign-in (OAuth), not the key: under Google Auth Platform add the `calendar.readonly` scope, and add your Gmail as a test user while the app is in Testing.
5. Copy `local.properties.example` into `local.properties` and set `MAPS_API_KEY`.
6. Open in Android Studio, sync, and run. Build → Build APK(s) makes the APK.

## Data model

```
users/{uid}                      profile: displayName, email (+ lowercase copies for search)
  plans/{planId}                 a plan (see data/Plan.kt)
  savedRoutes/{routeId}          name, mode, distance, duration, encoded path, steps
  friends/{friendUid}            one accepted friendship (stored on both sides)
friendRequests/{fromUid_toUid}   fromUid, toUid, names, status: pending | accepted | declined
shares/{ownerUid_type_itemId}    ownerUid, ownerName, type (plan | route), itemId, toUids, data (a copy of the item)
```

Settings, saved places and walking pace live on the device in DataStore.

Permissions are asked in context, never all at once: location and Google Calendar on the one-time *Before you start* screen after first sign-in (the next screen, Today, needs location, and that's when you've just chosen Google), and physical activity only when you start recording a walk or navigating, the only times steps are counted, and only once automatically. Each can be skipped and allowed later from the screen that uses it.

Google Calendar: after Google sign-in, the Calendar tab asks once for read-only calendar access (Google Identity Authorization API) and loads events from the Google Calendar API (`GoogleCalendar.kt`). The access token stays in memory only; nothing from your calendar is stored until you import an event. Imported plans keep an `importKey` so importing again skips them and the calendar doesn't show them twice. Without Google, import reads the phone's calendars through `CalendarContract` (`READ_CALENDAR`).

Security rules: you read and write only your own data; profiles can be opened one at a time and found only by exact email (lists are capped at one result); plans and routes stay private, and a share is readable only by its owner and the friends in its toUids; only the recipient can accept or decline a request, and the two friendship docs can only be written in the same batch that accepts it.

## Demoing without walking

- **Emulator:** Extended controls (`…`) → Location → **Routes**: pick start and end, **Play route**. The app sees real location updates. Most emulators have no step sensor.
- **Demo switch:** Settings → *Simulate walk on the Route screen*, then **Simulate walk (demo)** on the Route screen moves your dot along the real route. Without a step sensor, steps are estimated from distance and labeled "simulated."
- **Real phone:** the step counter works (allow "Physical activity"). GPS works on Wi-Fi only.

## AI usage

<!-- Course policy: use what you like, own what you submit, disclose it here. Edit this so it is accurate. -->
I used Claude (Anthropic) throughout this project:

- **Planning:** brainstorming app ideas, choosing XP features, the Show & Tell 1 plan (Firestore collections, security-rule plan, milestones).
- **Design:** low-fidelity wireframes of every screen, slides, and this README and the project page.
- **Code:** Claude wrote first drafts of most Kotlin files (screens, ViewModels, Firestore and Routes API code, step counting, Google sign-in) and the security rules, from my descriptions of what each feature should do.
- **My part:** deciding features and how screens should behave, setting up Firebase and Google Cloud (API keys, SHA-1, rules), integrating and building in Android Studio, fixing build errors with Claude's help, testing on the emulator and my phone, and asking for changes when something didn't work the way I wanted.

I've read and tested the code I'm submitting and can explain how it works.
