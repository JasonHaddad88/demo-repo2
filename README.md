# I HAVE BEEN CREATED ON A PC
## WILL I BE UPLOADED?

Let's wait and see!



---

# Nearby Walkie (Android)

Push-to-talk between nearby phones, with an optional bridge to real walkie-talkies.
Install [`dist/NearbyWalkie.apk`](dist/NearbyWalkie.apk) (Android 8.0 or newer).

## What it can and can't do

Phones have no transmitter or receiver for walkie-talkie frequencies (FRS, GMRS, PMR446),
and an app can't add one. To reach real walkie-talkies you need one real walkie-talkie
next to one of the phones.

| You have | What works |
| --- | --- |
| Two or more phones | They talk to each other in **Phones** mode |
| Phones and one walkie-talkie with VOX | Phones talk with every walkie-talkie in its range, through **Radio bridge** mode |
| One phone, no walkie-talkie | Nothing to talk to |

## Phones mode

1. Connect all phones to the same Wi-Fi, or to one phone's hotspot. Internet isn't needed.
2. Turn the radio on in the app and pick the same channel (1–22).
3. Hold the button to talk.

App channels are separate from the channels on a real walkie-talkie. Some guest and public
Wi-Fi networks block phones from reaching each other; use a hotspot there.

## Radio bridge mode

Use this on one phone that stays beside the walkie-talkie. The other phones use Phones mode.

1. Set the walkie-talkie to the channel you want and turn on VOX (voice-activated transmit).
2. Put its speaker and microphone against the phone's, or connect them with an audio cable
   made for that walkie-talkie.
3. Select **Radio bridge** and raise the media volume until the walkie-talkie transmits.
4. Set the slider so the level bar stays left of it when nobody is talking, and passes it when
   someone does.

Use one bridge per channel. Radio rules differ by country and may restrict retransmitting or
require a licence, so check yours. Sound isn't encrypted: anyone on the same Wi-Fi or radio
channel can listen.

## Build

Needs JDK 17+, Gradle 8.13+ and the Android SDK (platform 36).

    gradle :app:testDebugUnitTest :app:assembleRelease

The APK is signed with the debug key of the machine that builds it. Android refuses to
update an app signed with a different key, so uninstall the old copy first.

---

# Webneneh (Android)

Live news and alerts for Lebanon, in Arabic, English and French. Source in [`webneneh/`](webneneh).

- **Live:** headlines from public news feeds, sorted into accidents, road closures, traffic,
  security and protests, weather and fires, economy, world records, sport and politics. Checked every 1 to 3 minutes
  while the app is open (world records hourly).
  Reports of one event share a card that lists the other outlets. Different roads, and a road being
  blocked or reopened, are always kept apart. Search covers headlines and outlets.
- **Filters:** hide an outlet or a single story from its menu (⋮); hide words, opinion pieces or whole
  topics in Settings. Alerts respect hidden outlets, words, opinion and stories too.
- **Near me:** stories within 5 to 50 km of your approximate location or a town you pick, with an
  option to be alerted only to those. The location stays on the phone. Alerts use the place where the
  app was last opened.
- **Map:** the past day's incidents pinned on a map the app draws itself, or the Waze live map with
  jams, accidents and closures reported by drivers.
- **Info:** emergency numbers, fuel prices, Beirut airport arrivals and departures, electricity news,
  the dollar rate, weather and recent earthquakes.
- **Home screen widget:** the latest urgent story and road closures. Resizable; follows the app's theme, filters
  and chosen place. Updates about every 15 minutes, or at once with its refresh button.
- **Settings:** light, dark or automatic theme, alerts by topic, place or word, filters, and news languages.

## Good to know

- Phones fetch everything straight from the sources; there is no Webneneh server. Alerts therefore
  come from checking: about every 15 minutes, or every 2 minutes with **Live watch** on.
- MTV, Annahar, IMLebanon, Libnanews and Naharnet are read from their own feeds; the rest come through Google News.
- Fuel prices are the Energy Ministry's table as reprinted by MTV or Annahar, because the ministry's own page
  turns away apps. They are hidden once two weeks old. Flights come from the airport's official board.
- No official power cut schedule can be read by an app, so the electricity section shows news instead.
- Pins mark the town or area a headline names, not the exact spot. Larger towns use GeoNames
  coordinates (CC BY 4.0); the rest were set by hand. The outline is from Natural Earth.
- Topics are guessed from the words in each headline, so some stories will be misplaced.
- Stories must name Lebanon, or come from a Lebanese outlet and mention nothing foreign. News from
  American towns called Lebanon is filtered out.
- Outlets include MTV, LBCI, Al Jadeed, OTV, the National News Agency, Annahar, Elnashra, IMLebanon,
  Lebanon Debate, VDL News, Al Akhbar, L'Orient-Le Jour, Ici Beyrouth and Naharnet, mostly through Google News.
- Sources: Google News, Naharnet, Beirut airport, Waze, Open-Meteo, USGS and Exchange Rate API. Check each
  one's terms before publishing the app or making money from it.

## Build

    gradle :webneneh:testDebugUnitTest :webneneh:assembleRelease
