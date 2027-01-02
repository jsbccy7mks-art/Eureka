# Changelog

## 0.99.154

**Smoother Home.** Also Discover, Your picks and Live TV's Movies and Series, which share its layout.

- **Moving down glides.** The next row is put together while you rest on the one above it. Until now that happened as you pressed Down, which held up the first few frames.
- **Moving along a row** has the next cards ready as well.
- **The top of the page changes sooner, and all at once.** The pictures, logos and colours of the cards on either side are read while you rest, so the picture fades in properly instead of jumping.
- **No more flash when you leave a trailer.** The old title's picture used to show for a moment first.
- **Less drawing:** the background glow changes colour together with the picture, instead of redrawing the whole page for most of a second afterwards.
- **The frame rate counter says more:** how long each frame spends in Axon ("app"), being handed over ("draw") and on the graphics chip ("chip"), in milliseconds.

## 0.99.153

**Your own colours, part by part.**

- **New: Edit your colours** (Settings, Appearance, Style, in the Axon look). Choose a colour for each of these, and everything they affect follows:
  - **Background,** behind Home and every other page, and **Menus and panels.**
  - **Glow,** top left and bottom right.
  - **Seek bar:** films, live TV and music, the player's buttons, Continue watching lines, and how far along a programme is. It can be one colour or blend into another.
  - **Highlight,** the button or row you're on, and **Card outline,** around the poster you're on.
  - **Small details:** small headings, icons, switches, badges and markers.
- **A preview beside them** shows each change, and the rest of Axon changes with it.
- **Any colour you like.** Pick a ready-made one, use the Colour, Strength and Brightness sliders, or type a colour code.
- **Anything you leave alone** is on Automatic and follows your two main colours, as before. **Start again from** sets everything to one of the ready-made themes, to change from there.
- **Words stay readable.** Backgrounds only go as light as you can read on, and the words on a highlight turn black or white to suit it.
- **Glow strength** has two more choices: Off and Strong.
- **Your glow colours now show on Home.** With Colour from artwork on, the glow followed the title you were on, whatever your theme. Choosing your own now comes first.

## 0.99.152

- **Fixed: a crash on a title's details page.** TMDB lists someone twice when they play two parts, and the cast row couldn't show the same person twice. They now appear once, with both parts named.
- **The same thing can't crash any other list.** Rows, columns and grids all over Axon now cope with something turning up twice, such as an add-on listing an episode two times.

## 0.99.151

**Updates that are fast from the first minute.**

- **Android now prepares Axon while it installs an update.** Until now a new version ran the slow way at first, and Android only prepared it once the box had been left idle for a while. With updates this often, that could be much of the time. Each release now comes with a small file that says what to prepare, and the updater hands it over.
- **Installing is simpler.** On Android 12 and up it no longer asks a second time. Axon closes when it's done, so open it again from your TV's home screen. Installing takes a little longer than before, because of the preparing.
- If the new way doesn't work on a box, the usual installer opens instead.
- **New: Prepared for full speed** (Settings, System, Diagnostics) says whether Android has done it for the version you have.
- This starts with the next update: this one is still installed by the old updater.

## 0.99.150

**A new look for what to watch next,** at the end of a film or series, to match the details page in every theme.

- **What's next is on the left:** a dark, neutral side with a smaller logo, the facts on one white line, three lines of the story, and matching Play and Details buttons.
- **What you just watched is on the right:** the credits, with "How was it?" under them.
- **All the suggestions are in a row along the bottom.** Going along it changes the page above. OK opens a title's details page, and Up goes to its Play.
- The picture is TMDB's best one, in full size, with the trailer playing quietly behind as before.

## 0.99.149

**What to watch next, at the end of a film or series.**

- **Fixed: the remote getting lost.** Moving to another suggestion threw away the buttons it was on. They now stay put while the title changes above them, and Right always lands on the next one's Play.
- **It no longer closes while you're choosing.** When the credits finished, the player shut and left you on the page behind it. The suggestions now stay until you pick one or press Back.
- **Up, Down, Left and Right go where you'd expect** between the rating, the credits window and the buttons.
- **The credits window is smaller,** less than half the size it was.

## 0.99.148

**Live TV at the right refresh rate.**

- **New: Match frame rate for live TV** (Settings, Live TV, Watching). UK channels are 25 or 50 pictures a second, which doesn't divide evenly into 60 Hz, so football and slow pans looked slightly jerky. Full-screen channels now put the TV on 50 Hz when they need it.
- It stays at 50 Hz from one channel to the next and in the channel list, so the screen doesn't blank each time, and goes back when you leave Live TV. American channels keep 60 Hz.
- The screen may go black for a moment when it changes. It's on to begin with; turn it off if you don't like it. HDR channels are left as they are.

## 0.99.147

**Smoother categories in Live TV.**

- **Moving through the categories is lighter.** A press used to put the whole page together again. Now only the highlight moves, and the channels change once you rest on a category.
- **Opening a category is smoother.** The list takes its full width in one go and slides over, instead of laying out every word again in every frame.
- **Logos appear without a letter flashing first** in the long lists. Channels whose logo won't load still show their letter.
- **Big categories open sooner,** such as PPV and events: only the channels on screen are looked up in the guide first.
- **Fixed: holding Back to open the channel in the corner.** It opened full screen, then closed again as you let go.

## 0.99.146

**Watch sport again, from your channels' catch-up.**

- **New: a Highlights row on the Sports page.** Highlights shown in the last few days for the leagues, teams and fights you follow, on channels that have catch-up. OK plays one from its start. Each is there once, from the best channel that has it, and there are no scores on the cards.
- **Results can be watched again.** OK on a match or fight that's over offers its highlights or the whole of it, whichever catch-up has. It used to open the channel live.
- If the version of a channel a match was on has no catch-up, Axon uses another version that does, from any of your playlists.
- Under-18, reserve and women's matches of the same clubs, old seasons and "classic" games aren't mistaken for the match you want.

## 0.99.145

**The same channel has the same guide in every playlist.**

- **Fixed: BBC One could have a guide in one playlist and none in another.** Matching only went by the provider's own name for the channel ("BBC ONE YK LI"). It now also knows what the Tidy list knows: that both are BBC One.
- **Versions of a channel share a guide.** If the 4K one has no listings and the HD one does, both show them.
- **A guide you chose that has nothing in it any more** no longer leaves the channel blank. The channel gets one automatically, and yours comes back when it has listings again.
- **When a channel's own guide runs out,** another one follows on, even if its times were a little different.
- **New: turn off Recently watched.** Settings, Live TV, Channel lists. It takes it off the top of the category list in Live TV and the guide.

## 0.99.144

**The TV guide fills its gaps from all your playlists.**

- **Your playlists help each other.** A channel with no listings gets them from the same channel in another of your playlists. The order is its own guide, then your other playlists, then the backup guides.
- **Holes in the day are filled too.** If a channel's guide stops early, skips a few hours or says "No information" for some of the day, only that part comes from another guide. The rest stays as it is.
- **Only when it's sure.** The channel has to match by name and country, and for part of a day the two guides have to keep the same times. Otherwise it's left blank. Guides you chose yourself aren't touched.
- **Updating several playlists** reads every playlist's own guide first and fills the gaps afterwards, so their order doesn't matter. Adding a playlist gives the others a chance to use its guide.
- **The guide is checked each time you open Axon.** It already loaded in the background after a full start, but if the box had only been asleep it could take another half hour to notice that the guide was old.

## 0.99.143

**A calmer details page**, for films and series, in every theme and every layout.

- **Better pictures.** TMDB's best-liked picture without writing on it, in full size. Your add-on's is used when TMDB has none (it needs your TMDB key).
- **A dark, neutral left side,** so the words read over any picture. The theme's coloured haze is gone from this page; Adaptive art keeps a faint glow.
- **The story is on the first page,** three lines of it. The rest is one press down, as before.
- **A smaller title,** by about a third, and soft white lettering for who made it instead of the theme's colour.
- **The facts are on one line:** age rating, year, length, genres, IMDb score and your match.
- **The buttons match:** one height, one shape. Play is the bright one.
- The 4K, Dolby Vision and Atmos badges are gone. They said what was on offer, not what would play.
- **Fixed:** a rare crash when a page opened at the same moment as Axon first read your ratings.

## 0.99.142

**No Dolby Vision now means no Dolby Vision** (Settings, Playback, HDR). It let some through in three ways:

- **It didn't recognise some names.** Files marked "Dolby.Vision" or "DolbyVision", or written in fancy lettering, got past it. It now knows them all.
- **It gave up too soon.** If the first add-on to answer had only Dolby Vision, Axon played that without waiting for the others. It now waits for them.
- **It trusted the name.** A file that is Dolby Vision without saying so still played that way. Now the Dolby Vision part is taken out as it plays, leaving the ordinary HDR10 picture.

Some files have no ordinary picture underneath. For those, Axon goes to another version, and only plays one if there's nothing else or you chose it from the list yourself.

- The format check no longer suggests switching this setting back to Auto.
- If the first add-on has nothing to play, Play waits for the others rather than showing the list.
- When an add-on is slow, Play goes ahead after 12 seconds with the best version found so far. Before, it could miss the ones that had just come in and show the list instead.

## 0.99.141

- **The list of sources no longer flashes up when you press Play or Resume.** Axon went on choosing a source after it had already chosen one: each time another add-on answered, and again after six and twelve seconds. That threw away the start it was in the middle of, showed the list for a moment, and began the film again.
- **Films start sooner** for the same reason: they're only started once. It mattered most when the TV has to switch to the film's frame rate first.
- If a film can't start, you still get the list.

## 0.99.140

- **New series could miss a big new title, as it did with Harry Potter.** One that TMDB hasn't linked to IMDb yet, which happens with brand-new ones, was left out and could take the whole row with it. Axon now finds it another way, and asks again if TMDB doesn't answer about one.
- **What everyone is looking at today comes first in New series.** Something that came out yesterday is at the front straight away, before it has climbed TMDB's popularity list.
- The same fault could empty other rows now and then, such as Hidden gems and the season's row, and hide the cast and episode pictures of new titles. Those are fixed too.
- **HBO Max in Discover.** It's under Service with the others, and counts in New on your services. It also has its own collection in Collections, Streaming services, and is on the web version's Discover.
- **Seven posters across in Discover, not six.** When you choose a filter, the posters now fill the page from edge to edge, with no gap on the right.
- **Smoother going down a long list there.** Only the posters near you are kept on the page; before, every one you'd passed was still being drawn.

## 0.99.139

- **New series, a new row on Home.** Series that started in the last six weeks, the most popular first, so a big release is there the day it comes out. It's looked up again every three hours.
- It has series in English, and those in other languages that are on a UK streaming service. News and chat shows are left out.
- The line over the picture says when each one started, and **See all** at the end of the row goes further down the list.
- It sits just under Up next. Move, rename, resize or hide it in Settings, Home, like any other row. It needs your TMDB key.

## 0.99.138

A second look at the last few updates, putting right what wasn't good enough.

- **Lighter cards.** Every poster and button used to keep six animations ready, just in case. Now only the one you're on has any, so pages open and scroll with much less work.
- **The highlight keeps still on a slow TV too.** It judged by the clock whether a list was about to move, so one heavy moment could bring the jiggle back.
- **Cards that open wide** (More like this, and Home in the Showcase look) open under a still outline, and the rest of the page isn't rebuilt while they do.
- **Posters got ready for wide rows and large cards** were the wrong picture or too small, so they loaded twice. Fixed.
- **Sorting films and series steps aside** the moment you press a button, and always gives way to what's on screen.
- **Fewer films in Other.** A title TMDB didn't answer for was put in Other for a month. Now it's asked again a moment later, and the next day if need be. Everything in Other gets another go with this update.
- The sidebar, the seek bars and the switches in Settings move without rebuilding what's around them.

## 0.99.137

- **A still highlight everywhere.** On every press the highlight used to jump to the next thing and get pulled back as the list caught up. Now it stays put and the list glides under it, as in the channel list: Home, Discover, Movies and Series, Collections, Library, a title's page, cast pages, Search, Music, Sports, Sources, the player's panels, channel categories and all of Settings.
- **From poster to poster,** where a row isn't moving, the outline glides across instead of fading out and in.
- **Lighter scrolling on Home.** Posters don't fade or shimmer while you're moving, and the big picture and its colours change only once you've stopped.
- **Posters are ready sooner.** The next two rows' posters are loaded before you reach them. Axon was also getting the wrong versions of them ready, so they had to load again as you arrived.
- Buttons and list lines no longer get bolder or swell when highlighted, which nudged everything beside them.
- Music and cast pages no longer start two scrolls at once.

## 0.99.136

- **Films and series are sorted much faster.** Axon now looks up several at once and carries on while a trailer or a channel plays. Before, it waited for the TV to be completely idle between small batches, so most titles were still sitting in Other.
- **Being sorted** is a line of its own in Movies and Series, with how many are left. Other is now only for titles that couldn't be found, and those already there are tried again.
- More names are recognised: extra codes and brackets, slightly different titles, and the wrong year.
- One title that can't be looked up, or a dropped connection, no longer stops the rest for half an hour.
- New category: Music and concerts.

## 0.99.135

- **Movies and Series in Live TV.** Two new tabs, beside the guide, with the films and series that come with your playlist. They look and move like the rest of Axon: the same big picture, rows and posters as Home, and the same category list as your channels.
- **Sorted by Axon, not the provider.** For you, New, Top rated, 4K, the main genres, Collections, and other languages folded away in one place. Adult has its own section at the bottom.
- **Each title once.** Its 4K, HD and other language versions are together, and your language in the best picture plays first.
- **Titles open on Axon's own page,** with trailers, cast and episodes, and carry on from Continue watching.
- **Posters, genres and ratings come from TMDB** when your TMDB key is in Axon: what's popular and what's new first, the rest bit by bit in the background. Until then a title shows the provider's own poster.
- The first time you open either tab, the list takes a moment to arrive. After that it's refreshed about once a day.
- Your provider's login is never stored with a title, and nothing you open in Adult is remembered.

## 0.99.134

- **TV guide: up and down stay on what's on now.** It used to go to whichever block was nearest, which could be the next programme. Go right to a later time and up and down stay at that time instead.
- **The guide moves like the channel list:** one highlight that stays still while the channels move under it, for a press or held.
- **Guide: OK plays the channel in the picture at the top, OK again opens it full screen.** Nothing plays just from resting on a channel any more, and the picture stays on the one you chose while you look around.
- **Guide: Back goes to now if you've gone to another time, then to the categories.** On channels with catch-up, Left goes into the past, so it no longer reached them.
- **Pause: the remote's play/pause key works with the controls or a menu open.** It was passed on to the box instead. A key sent twice for one press counts once, and pausing while the TV switches mode is kept.
- **Pause: the picture is checked.** If it's still going after a pause, Axon stops it, and Stream info says so under Last pause.

## 0.99.133

- **No more jiggle in the channel list.** A single press of Up or Down now moves the channels under a highlight that stays still, the same as holding does. Before, the highlight dropped a row and was pulled back each time.
- The highlight looks the same whether you press or hold, and OK straight after a press always goes to the channel you've just moved to.

## 0.99.132

- **Holding Up or Down in the channel list glides.** The highlight stays where it is and the channels run under it at a steady speed, a little faster the longer you hold, then settle on a channel when you let go. Before, the highlight jumped a row at a time and the list kept catching up with it.
- Channel rows are much lighter to draw, so new ones appearing no longer hold the list up.

## 0.99.131

- **Smoother channel list.** Moving through channels now only moves the list: the preview and programme details follow once you stop. The list glides at an even pace while you hold Down, and channels are read further ahead so rows are less likely to be blank.
- Fixed: keeping days of past programmes for catch-up (0.99.130) made channel lists slower to read.
- Background guide work waits while you're moving around.

## 0.99.130

- **Catch-up goes back the whole way.** Channels marked 3d (or any other number, up to 7 days) can be gone through in the TV guide for all of those days. Before, the guide only kept the last few hours, so there was nothing older to choose.
- Times the guide has no listings for are there hour by hour under the channel's name, so channels without a guide can be replayed too.
- **Hold Left in the guide** to go back two hours at a time, and Right to come forward again.

## 0.99.129

- **Episodes without a picture use another one.** When an add-on's picture isn't there yet, as with brand-new shows, Axon uses TMDB's (with your TMDB key), and otherwise the show's own artwork, instead of a blank card.
- **Sports finds your channels ahead of time.** After each guide update, Axon looks up every match and fight you follow for the next two weeks and keeps the answers, so the channel is already on the card and OK doesn't make you wait.
- **Up next catches up as soon as you finish an episode**, even when the next one isn't out yet, and the second half of a double bill shows as ready.

## 0.99.128

- **Sports finds your channels ahead of time.** After each guide update, Axon looks up every match and fight you follow for the next two weeks and keeps the answers, so the channel is already on the card and OK doesn't make you wait. Each one is checked again in the hour before it starts.
- **Up next catches up as soon as you finish an episode**, even when the next one isn't out yet: it then says Tomorrow, In 5 days or the date.
- **Double bills:** when two episodes come out together and you've watched the first, the second shows as ready, even if its listed date is a day behind (Harry Potter on Christmas Day).

## 0.99.127

- **Up next catches up as soon as you finish an episode**, even when the next one isn't out yet: it then says Tomorrow, In 5 days or the date. Before, it could stay as it was until Home was loaded again.
- **Double bills:** when two episodes come out together and you've watched the first, the second shows as ready, even if its listed date is a day behind (Harry Potter on Christmas Day).
- Release dates are checked again every few hours, so Tomorrow turns into New by itself with Axon left open.

## 0.99.126

- **Sports says who's showing it.** Upcoming and live matches and fights name the UK service they're on, next to when they start: "On DAZN" when a listing names it, or "Usually on Sky Sports or TNT Sports" when it only knows who has the competition. On the Sports page and on Home.
- **Your services** (Sports, top right): turn on the ones you have, and what they show gets a tick and is named first.
- OK on something that isn't in your TV guide now tells you who's showing it and when.
- Fixed: some UFC cards were shown as starting at midnight, nearly a day early, because their time was missing. The right time now comes from ESPN, and anything still without one says TBC.

## 0.99.125

- **Sports says who's showing it.** Upcoming and live matches and fights name the UK service they're on, next to when they start: "On DAZN" when a listing names it, or "Usually on Sky Sports or TNT Sports" when it only knows who has the competition. On the Sports page and on Home.
- **Your services** (Sports, top right): turn on the ones you have, and what they show gets a tick and is named first.
- OK on something that isn't in your TV guide now tells you who's showing it and when.
- English matches at 3 pm on a Saturday say they're not usually live on UK TV.

## 0.99.124

- Fixed: many adult channels were missing from the Tidy list's Adult section (groups called 18+, +18 or written in small capitals weren't recognised), and some were put together that shouldn't be.
- Fixed: the daily playlist refresh could be held up all evening by the small preview on Home.

## 0.99.123

- **Playlists refresh by themselves once a day**, so PPV and event channels have the latest names. Only while Axon is open, nothing is playing and you're not moving around. The guide follows. Turn it off in Settings, Live TV, Refresh playlists every day.
- If your provider doesn't answer, or suddenly sends less than half of its channels, the list you have stays.

## 0.99.122

- Tidy list: **PPV and events** has its own section in each country, with the slots that have something on first and the empty ones after them. Replays are a section of their own.
- Tidy list: **adult channels are back**, in an Adult section at the very bottom. Live TV never opens on it. (Kids profiles have no Live TV at all.)
- Fixed: Adult Swim was left out of the Tidy list.
- The names of event slots come from your provider, so they're as new as the last Refresh playlists.

## 0.99.121

- Tidy list: opening a country keeps it in view, with its subjects under it.

## 0.99.120

- **Tidy channel list.** Live TV shows each channel once, with a clean name, by country and then subject: Entertainment, Films, Sport, News, Kids, Documentaries, Music and so on, with the UK's own channels in their usual order. OK on a country opens it, Back closes it. The first time, it takes a moment to make.
- **The best version plays**: 4K before RAW before HD, going by the name at first and by the real picture once you've watched it. If one won't start, Axon tries the next by itself.
- **Versions** in the live player lists the others (and the other regions of BBC One and ITV1). The one you choose is used from then on.
- **Your region** (Settings, Live TV, Channel lists) sets which BBC One and ITV1 you see. London to start with.
- Headings, empty event slots and adult channels are left out. Event and replay channels, 24/7 channels and radio have their own lists.
- Hiding a channel hides all its versions. Favourites stay as they were.
- **The provider's own list is still there**: Channel list, above the categories, switches between them. The guide, zapping and the player's channel list follow the one you choose.
- "+1" is recognised in a few more spellings, also for the TV guide.
- Not tried on a real TV. The sorting was tested on the names in a real playlist's guide.

## 0.99.119

- **Fixed: a guide link that covers many countries could give a channel another country's guide** (Argentina's Discovery Turbo for the UK one). Axon now takes the one for the channel's own country, or leaves it empty.
- Guides made for your provider, which list its channels under their exact names, are matched by those names first.

## 0.99.118

- **Edit a playlist from your phone.** The phone page lists the playlists already on the TV: tap Edit to paste in a guide link, or change the name, server, login or playlist link. Open it in Live TV, Playlists, Add or edit on my phone.
- A guide link can fill the gaps in your provider's guide, or replace it.
- A new address or login is tried first, so a typing mistake leaves the playlist as it was. Favourites, hidden channels and chosen guides are kept. Passwords and links already saved are never sent to the phone.

## 0.99.117

- **Backup guides fill the gaps in your provider's TV guide.** Your provider's guide still comes first. Channels it leaves empty (or only calls "No information") get theirs from a free, ready-made guide instead. UK is on from the start; turn on other countries, or add links of your own, in Live TV, Playlists, Backup guides.
- **Better at recognising channels.** "UK| SKY SPORTS MAIN EVENT FHD", "Sky Sports Main Event 4K" and the guide's own short name for it are all the same channel. A US channel never gets a UK guide, and a +1 channel gets its times an hour later when the guide only has the main one.
- **Guide for this channel.** Hold OK on a channel to search the guides and choose one yourself, or move its times. Axon remembers it, also in backups.
- **How much is covered.** Each playlist says how many of its channels have a guide.
- If your provider's guide doesn't answer, what it last said stays, instead of the whole update failing.
- The first guide update after this one fetches everything again and takes a little longer.
- Not tried on a real TV. Matching was tested on a real UK guide's channel names.

## 0.99.116

- **Rewind and forward on every live channel.** Back 10, Pause, Forward 10, Back to live and the time bar are always in the live player's controls. A button is faded when there's nothing to move to: Forward and Back to live while you're live, and Back on a channel that can't be rewound.
- **Rewind works from the moment you go full screen**, also when the channel was already playing in the small preview, and without the picture reloading. It used to start only once you paused.
- **HLS channels can be paused and rewound too**, up to five minutes, like the others.
- **Leaving full screen doesn't reconnect the channel**: the preview carries on with the same stream.
- If a channel is too heavy for the box to play and keep at once (or the box is short of space), Axon stops keeping it and just plays it. Pausing still works.
- Fixed: after about five minutes on a channel, pausing or rewinding could still say LIVE, or go back to the wrong moment.
- Going further back than what's kept still carries on with the channel's catch-up, where it has it.
- Not tried on a real TV. The part that keeps the channel was tested against a pretend channel of each kind.

## 0.99.115

- **The Mac app and the website use this TV's posters.** Your poster link, Posters from a link and Clean posters go to your Axon account (in its locked vault, as some links have a key in them), so posters match everywhere. Change them here and they change there.
- Nothing changes on the TV itself.

## 0.99.114

- **The Mac app and the website can show more of your Home.** The TV now sends what's in its own rows along with your Home layout (For you, Because you loved, Hidden gems, your tastes, the season's row and public lists), so they appear there too, in the same order. Private add-ons' titles are never sent.
- Nothing changes on the TV itself.

## 0.99.113

- **Search is quicker.** A new setting, Search with (Settings, Add-ons), asks Cinemeta only (the default) or all your add-ons. Results show as each add-on answers instead of waiting for the slowest, the search starts sooner after you type, and typing more drops the old search at once. Channels, the TV guide and people are still searched.
- **Settings are tidied up.** Nothing is gone and your choices are as they were:
  - Home has the Home header and the sidebar settings.
  - Appearance's Style, Theme and Look are one group.
  - Trailers and sound, and Music, are sections of their own.
  - Appearance, Playback and Live TV each keep their finer points in Advanced, at the bottom.
  - Incognito is in Profiles.
  - System has a Diagnostics group: speed meter, trailer diagnostics, frame rate and the tests.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.112

- **Back from a title's page lands on that title again.** Since 0.99.111's quicker animations the page could be gone before focus was handed back, so it landed on another card.
- In Search, Back from a title goes to its card in the results, not to the keyboard.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.111

- **Quicker animations across the app**, so everything answers sooner: the focus ring, opening and closing a title's page, changing pages from the sidebar, the film player's side panels and pop-ups, Settings' panes and lists, and Home's title, text and picture. Home also shows the title you've stopped on a little sooner.
- Row scrolling, the slow effects (glow pulse, snow, artwork drift) and trailers' soft fade-in are as they were, and so is the live TV player.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.110

A speed update. Axon looks the same, apart from how a details page's trailer goes full screen.

- **Moving around answers sooner.** The glow's pulse made the whole app rebuild itself on the first press after a rest, and again when you stopped. Now only the glow is redrawn.
- **Details page trailers are played as simply as the Trailer button's.** They fade across to full screen in one step instead of growing there frame by frame, with no blending layer, and nothing hidden behind them is drawn.
- **Pictures load faster after an update.** The part of the app that loads artwork is compiled ahead of time again (the list still named its old version).
- **The film player's controls are kept ready**, so a press shows them at once, and they appear faster. Live TV's appear faster too.
- **Background jobs keep out of the way.** Account syncs, guide updates and the update check run one at a time, and only when you've stopped pressing buttons and no trailer or film is playing.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.109

- **The player's side panels end above the controls.** Episodes, Audio, Subtitles and Stream info used to run the full height of the screen, behind the title, seek bar and buttons. They now stop just above them with a soft fade, in films, series and live TV, and the one you're on always stays fully in view.
- The background behind the lists is darker, so the picture doesn't show through the text.
- Subtitles, Timing and look puts the controls away while it's open, as it needs the whole height.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.108

- **Episodes button in the player.** While a series plays, "Episodes" sits beside Next episode. It opens a list at the side, with your episode still playing behind it: each one's picture, number and title, a tick if you've watched it, or how much is left if you're part-way. It opens on the episode you're watching.
- Left and Right change season. OK plays the one you're on, carrying on from where you left it if you'd started it. Back returns to the controls.
- Episodes that aren't out yet show their date and can't be played. The spoiler shield, if you use it, blurs pictures here too.
- The next-episode countdown and the end screen wait while the list is open.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.107

- **Smoother trailers without Performance mode.** While a trailer plays, the things that keep redrawing the page hold still: the slow zoom on the artwork, the pulse of the selected card's glow (it stays lit) and the snow. The artwork hidden behind the trailer isn't drawn at all. They carry on when the trailer ends.
- **Much less fade above the top row.** On Home, Movies and Series the picture and trailer now carry on down behind the first row, so the soft lower edge falls behind the cards instead of over the picture. The picture is a little bigger in the Classic and Poster stage headers. Rows and text haven't moved.
- **Trailer diagnostics has a "Screen frames" line**: how many frames the screen drew in the last second, how many were late, and the slowest.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.106

- **The Billboard header's picture is brighter.** Its soft edges are gentler, so the picture (and trailer) is fully bright from about three quarters of the way across, instead of only at the far right, and it fades out a little lower, just before the rows. The title and text are where they were. Billboard is the header Cinema, Bold streaming and Showcase use.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.105

- **Home's trailer is bigger and brighter.** In the Classic header the picture (and its trailer) is a little larger, reaching further left and further down, and its soft edges are gentler, so more of it shows, like Nuvio's. The title and details stay where they were, and the rows are at the height they were.
- **Hide sidebar until Left.** New switch in Settings, Appearance, Style (off by default). On, the sidebar stays out of sight and every page uses its room; pressing Left at the edge of a page slides it out over the page, and it slides away again when you pick a page or press Right or Back. Not used by the Showcase look, which has its top bar instead.
- Not tried on a real TV; it only builds and runs its tests here. If Left doesn't bring the sidebar out on some page, tell me which.

## 0.99.104

- **A panel that shows what the trailer player is really doing.** Settings, Appearance, Motion and sound, Trailer diagnostics (off by default). In the top-left corner it shows where the trailer came from (which way of asking YouTube, or IMDb, or the web player), the picture size and bitrate the player actually got, the codec and the decoder (and whether that decoder is software), the display's refresh rate, dropped frames, how much is buffered, download speed, how many times it ran dry, and how long the first picture took. If a trailer lags, the numbers say why.
- **Trailers buffer deeper, like Nuvio's.** The picture waits for five seconds before it starts and keeps up to two minutes ahead, so a slow patch in the download doesn't show as a stutter. The memory it may use is 100 MB, or 48 MB on a box with 2 GB or less. Theme tunes and music are unchanged.
- **If one trailer won't play, the title's next one is tried.** Axon now keeps up to five of TMDB's trailers for a title, best first, and tries the next two before falling back to IMDb's trailer or the web player.
- **Trailers that come as one stream (HLS) are held to your Trailer quality setting**, and take the best picture inside it.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.103

- **Trailers pick the easiest picture for your box.** At the same size, Axon now takes H.264 first, then VP9, then AV1, and the lower frame rate before a 60 fps copy (before, 60 fps came first, so a 1080p60 VP9 could beat a plain 1080p H.264). The size itself still goes by your Trailer quality setting.
- **Two more ways of asking YouTube for a trailer.** When YouTube refuses the first way, Axon now also asks as the Android app and the Vision Pro app, the two ways NuvioTV uses. Not tried against YouTube from here, so they may be refused too, then the web player or IMDb stands in as before.
- **Settings, Test trailers is fuller and fairer.** It checks two film trailers and one demo at 4K, with the reason each way of asking was refused. A refusal on one no longer makes the next one skip and repeat its message (the theme tune line used to show the 4K video's result).
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.102

- **The sidebar works again.** 0.99.101 told everything behind the Sources list that it could take focus, which also overrode the sidebar's own settings and broke it. That is now only said while the Sources list is up.
- **Home, Movies and Series: the rows are back where they were.** 0.99.101 moved them lower; they sit at their old height again. The picture and trailer stay a little higher than before, so the rows still cover less of the trailer.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.101

- **Sources from the player: the version you were watching is first, and the list can't lose focus.** It goes to the top of the list with its "Now playing" tag and has focus, even when your source settings (like "Ready to play only") would have hidden it, so OK carries on with it and Down moves to the others. The page behind the list (a film's page, a collection) can no longer take focus, which is what left the remote on something you couldn't see, and the list takes focus back whenever it doesn't have it, instead of asking once.
- **Library: a Watched switch that says what it does.** The one "Unwatched" chip (lit meant "only what you haven't played", unlit meant everything) is now Unwatched, Watched or Both, so you can see which you're on and look at what you've watched. The sort called "Watched" is now "Last seen", so the two don't look alike. It still opens on Unwatched.
- **Home: a match, fight, mood tile or the "rate a few films" card no longer plays the last title's trailer in the header.** Moving onto one now clears the header, as the trailer belongs to a title you're resting on.
- **No trailer behind the screensaver.** A trailer playing in the header (or on a details page) kept going under the screensaver, sound and all. It now stops when the screensaver starts and starts again, after its usual wait, when you press a button.
- **Home, Movies and Series: the rows sit a little lower and the picture (and trailer) a little higher,** so the rows cover less of the trailer.
- Not tried on a real TV; it only builds and runs its tests here. How much lower and higher is a first guess, so tell me if it needs more or less.

## 0.99.100

- **Sources from the player: the list takes focus.** Pressing Sources in the player could leave nothing highlighted, so the next button press went to a page behind the list. The list asked for focus once, at the instant it opened, before its first row existed (it opens with its sources ready when the details page already fetched them). It now asks again, a few times a second, until something in the list has focus, as the Live, Guide and Details screens already did.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.99

- **Next episode: the Sources list no longer flashes before the loading screen.** After you pressed Next episode and the TV had matched its frame rate, the list of versions showed for a moment (longer since 0.99.98, which looks up subtitles for the exact file first) before the player opened. The starting screen now stays up from the moment a version is chosen until the player takes over. If a start fails, the list still comes back with its note.
- **Pause: scrubbing can't stay on.** Holding Left or Right turns the sound off while you scrub. If the key release got lost, that could stay on; it now ends when any key comes up, when you press pause, or when no key has been pressed for a moment. This is a guess at why a pause sometimes stopped the sound but left the picture running (it is rare, so it could not be reproduced). A box that keeps the picture going by itself with tunneled playback on is another possible cause, and that one can't be fixed from the app.
- **Stream info shows "Scrubbing mode" and "Tunneling".** If a pause ever does split sound and picture again, open Stream info and these two lines say what was on at the time.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.98

- **Subtitle timing: a subtitle made for your exact file comes first.** Axon used to ask your subtitle add-ons for the title only, so they had no way to pick the subtitle made for the release you were playing; one made for another cut or frame rate starts right and drifts. It now sends each add-on the playing file's name, size and hash (the OpenSubtitles hash, read from the start and end of the link with two small requests) as soon as the version is chosen, and uses what comes back. If that finds nothing it falls back to the title-only list, as before.
- **Subtitle timing: a fix for several subtitle files from one add-on.** Files from one add-on in one language all had the same name, so after you nudged the timing the app could read a different file than the one playing, and the menu showed identical entries. They are now numbered: "English · OpenSubtitles", "English · OpenSubtitles (2)".
- **Auto sync (Subtitles, Timing and look).** Pick an add-on subtitle, press Auto sync, and keep watching. Axon listens to the film's speech, matches when people talk against when the subtitles are on, and moves the subtitles (up to two minutes either way) and, if they run at another speed (the 25 and 24 frames a second mix-ups against 23.976), stretches or tightens them. It needs a few minutes of talking, only changes anything when the match is clear and comes up again half a minute later, and tells you what it did ("moved 1.4 s earlier"). Kept for that title, and Left and Right on Sync still fine-tune it (the Sync control now goes up to 5 minutes).
- It can only listen to sound the box decodes itself. Sound passed on to your TV or amplifier as it is (Dolby passthrough) never reaches Axon, and it says so.
- Not tried on a real TV or box; it only builds and runs its tests here. The matching was tuned on made-up audio, so expect it to need adjusting on real films.

## 0.99.97

- **Sources: the version you were watching is tagged "Now playing", and the one used last time "Last used".** Press Sources in the player and the version you were watching has a gold "Now playing" tag at the start of its tag line. Open Sources from a film's or episode's page and the version you played last time for it has "Last used". Axon remembers one version per title, so for a series "Last used" shows on the episode you watched most recently.
- Not tried on a real TV; it only builds and runs its tests here.

## 0.99.96

- **Dolby Vision films: skipping no longer flashes the screen.** Every jump makes the video decoder start over, and on a Dolby Vision film that can make the TV drop out of Dolby Vision and back. Now Left and Right (tapped or held) move the seek bar along at once, and the picture jumps a single time, about half a second after the last press, instead of once per press. The bar and its time show where it will land. Films that aren't Dolby Vision (and Dolby Vision played as HDR10) still jump straight away.
- **The end-of-film recommendation page: the small window with the credits moves to the top right.** It sat at the bottom right, over the end of the suggestion's story. The story and the Play and Details buttons now have the bottom of the screen to themselves.
- Not tried on a real TV or box; it only builds and runs its tests here. If the Dolby Vision flash is the box itself dropping out of Dolby Vision, you may still see one flash per jump, but far fewer.

## 0.99.95

**Fixed: the Axon account no longer signs the TV out after an update. And if it ever does sign out, Settings says why.**

- The account's sign-in renews itself with a key that works only once. The new one is now saved to the TV's storage the moment it arrives (before, it was saved a moment later in the background, so an update closing the app right then could leave the old, used-up key behind, and the account then refused it and signed you out).
- Only a plain "this sign-in is finished" from Axon signs the TV out now. A busy account, a dropped connection or an odd reply keeps you signed in and tries again later, and one refused request no longer ends the sign-in.
- Settings, Accounts, Axon account says why when the TV is signed out and it wasn't you: the key had been used already, Axon didn't recognise it, or the TV couldn't read it back from its secure storage. If it still happens, that line says which.
- The website and the Mac app got the same fix (the Mac app also keeps a copy of the sign-in in a file of its own, saved to disk at once).
- Not tried on a real TV or with a real account; it only builds and runs its tests here, with the account's replies faked. Worth a look: update from the previous version and check Settings, Accounts, Axon account still shows you signed in.

## 0.99.94

**Your Home layout now goes to your Axon account, so the Axon website and the Mac app show the same rows in the same order.**

- With the Axon account signed in and this profile linked, the TV sends its Home layout to the account: the rows in their order, which of them are switched off, their names, and your Top 10 charts. It goes a few seconds after you change the layout or add, remove or move a Top 10 chart, and again with each sync (it is only sent when it changed). Kids profiles don't send one.
- The website and the Mac app (the newest versions) then follow it: hidden catalogues stay hidden, the order matches, and Top 10 rows show with the streaming service's logo and small white numbers. Rows that only the TV has (For you, Collections, your teams, fights, public lists) aren't shown there yet; until the TV has sent a layout they show their usual Home.
- Your TMDB and MDBList keys, TorBox key and add-ons already travel through the account (0.99.92); nothing changes there. If Settings, Accounts, Axon account says to sign in again, do that once so this TV can open them.
- Not tried on a real TV or with a real account; it only builds and runs its tests here. Worth a look: change a row's order or hide one in Settings, Home layout, wait a few seconds, then open the website or the Mac app and check its Home.

## 0.99.93

**Playback: the frame rate hint is on by default, Stream info fits the screen and scrolls, and Prefer HDR and Prefer Dolby Vision are firmer.**

- Settings, Playback, Advanced, Tell the decoder the frame rate: now follows Match frame rate until you switch it by hand. With matching on (the default) the film's rate is found before it starts anyway, so telling the decoder costs no extra wait; with matching off it stays off. Switch it off yourself to keep it off whatever matching does.
- Tunneled playback and the other Advanced switches stay off. Tunneling has frozen the picture or darkened the first Dolby Vision start on some Amlogic boxes, so it is yours to try, not a default.
- Stream info (the player's side panel) no longer runs off the bottom of the screen: a long value goes under its label instead of wrapping in a thin column, and Up and Down scroll the list when it is still taller than the screen.
- Prefer HDR and Prefer Dolby Vision now rank those versions above normal ones of the same resolution even when the normal one is from a top release group with a good record here (before, a strong normal release could still beat the second choice). The second choice stays above normal ones too, only a little behind the first. A 1080p still never jumps above a 4K for this.
- Not tried on a real TV; it only builds and runs its tests here. Worth a look: play a film with Stream info open and scroll it with Up and Down; and, with Prefer HDR on, a title that has both HDR and normal versions.

## 0.99.92

**One sign-in: with your Axon account signed in, add-ons, your TorBox, TMDB and MDBList keys and profiles match the Axon website and the Mac app.**

- Settings, Accounts, Axon account. Sign in again on your phone once (the password is needed this time, to open the keys the account keeps; it is used there and then, and only a key made from it is kept, encrypted). The account's add-ons and keys then come to this TV, and what you've set up here goes to the account.
- Add-ons are matched by their address. One you add or remove on any screen is added or removed on the others the next time they sync (the TV syncs right after you install or remove one). Cinemeta and switched-off add-ons stay put. An add-on that can't be installed yet (it needs setting up on its website first, or can't be reached) is tried again next time.
- Keys: a key on one side only is copied across. If a key differs, the side that changed since they last agreed wins; if both changed, this TV's wins. Taking a key off this TV doesn't remove it from the account.
- Profiles are matched by name. A profile here that the account doesn't have is added to the account, with its PIN saved the way the website saves one; a profile only the account has is added here with no PIN (the account keeps only a scrambled copy of it that can't be turned back into the number). Deleting or renaming a profile isn't carried across, and a profile you delete here isn't made again.
- Not carried: looks, playback and Home layout settings (use a backup for those), and the Simkl and Stremio sign-ins.
- Settings, Accounts, Axon account has a Sync now row for add-ons, keys and profiles too, and says what moved.
- Not tried on a real TV or with a real account; it only builds and runs its tests here, with the account and add-ons faked and the scrambling checked against values made by the website's own maths. Worth a look: sign in, then check Settings, Add-ons and your keys against the website.

## 0.99.91

**New: Incognito (Settings, Accounts). Fixed: focus getting stranded on "Your 2026" after marking something watched.**

- Incognito is an On/Off switch for the profile you're on. While it's on, nothing is kept from what you watch, search or play: no Continue watching or resume points, no watched marks from playing, no Up next, nothing in Your year, nothing sent to Simkl, Stremio, Nuvio or your Axon account, and no recent searches, channels, songs, remembered sources or subtitle timing. A small "Incognito" appears beside the clock as a reminder.
- What you do by hand still counts (marking watched, the library, ratings), and titles you already have a resume point for still resume. Add-ons and your debrid service still see the streams you open; Incognito only stops Axon keeping records. A backup copy made for someone else leaves the switch out.
- Marking a title watched from a card's menu on Home now puts focus back on that card (or the one beside it), and if no card can take it the top of Home does. Focus that lands on the "Your 2026" button any way other than pressing Up goes back down to the page.
- Not tried on a real TV; it only builds and runs its tests here. Worth a look: marking watched from a Continue watching card and from a poster, then pressing a direction; and Incognito on, play a few minutes, back out, Continue watching unchanged. Marking watched from the title page isn't changed.

## 0.99.90

**Optional sign-in to your Axon account: Continue watching, watched episodes and your Watchlist match the Axon website and the Mac app.**

- Settings, Accounts, Axon account, then Sign in on my phone. The phone page asks for the email and password of the account you use on the website; the TV keeps only the sign-in session (encrypted), never the password. Axon works exactly as before if you never do this.
- Each TV profile links to one profile of the account (it picks the one with the same name, or the only one; otherwise you choose). Signing in once covers the whole TV.
- The first sync merges both sides (newest wins, nothing is removed), then only changes move: where you got to while you watch, films and episodes marked watched or unmarked, titles taken out of Continue watching, and Watchlist adds and removals. Syncs when Axon opens, on switching profile, on coming back to Axon and every 30 minutes. Films and episodes with IMDb ids only; live TV is never synced.
- Not included yet: add-ons, your TorBox key, creating TV profiles in the account, and Simkl.
- A backup file doesn't carry the account sign-in (it belongs to one TV), and a copy made for someone else leaves the account out entirely.
- Not tried on a real TV; it only builds and runs its tests here, against a pretend account server. Worth a look: the phone sign-in page, the profile choice, and that a title you finish on the TV shows as watched on the website.

## 0.99.89

**The HBO Max logo on the Top 10 row now shows "HBO" in white.**

- TMDB's HBO Max logo has black lettering that disappears on the dark page. Axon now uses its own copy of the logo (a cut-out of the one you sent: white "HBO", purple-to-blue "max", transparent background), so it also appears without a TMDB key. The other services still use TMDB's logos.
- Not tried on a real TV; it only builds here. Worth a look: the size and spacing next to the title, and the letter edges.

## 0.99.88

**Dolby Vision micro-stutter: Stream info now shows the frame timing, and Settings, Playback, Advanced has six switches to try one at a time.**

- Everything new is off. Playback stays exactly as it was until you turn something on.
- Stream info (the player's side panel) adds: what the file says its frame rate is, what the video decoder was set up with, how many frames were skipped as well as dropped, how evenly frames reach the screen (how many gaps match the film's rhythm, the longest gap, how early frames are ready) and how the last TV switch went. For a smooth 23.976 film on a 23.976 Hz TV nearly all gaps match; on a 59.94 Hz TV they alternate and few do.
- The TV switch before a film used to count as done even when the TV hadn't switched within 4 seconds. It now says so in Stream info ("Timed out after 4.0 s: asked for 23.976 Hz, the TV said 59.94 Hz"). The film still starts then, as before.
- Advanced: tell the decoder the frame rate (many MKVs state none); feed the decoder one frame at a time; tunneled playback (films only); only Axon sets the refresh rate (Android stops asking the TV for its own during a film); Dolby Vision profile 8.1 played as the HDR10 picture underneath, which uses the box's ordinary HEVC decoder; Dolby Vision keeps the TV's own refresh rate (other films still switch).
- Not tried on a real TV; it only builds and runs its tests here. The options are experiments: tunneling in particular has frozen the picture or darkened the first Dolby Vision start on some Amlogic boxes. If a film's stutter goes away with one of them, tell me which, and look at Stream info for the numbers.

## 0.99.87

**Top 10 rows on Home show the streaming service's logo to the left of the title.**

- Netflix, Prime Video, Disney+, Apple TV+, Paramount+, HBO Max, Hulu, Peacock, Crunchyroll and STARZ get their wide TMDB network logo in its brand colours with a soft drop shadow. Other services stay text-only. It works in both row styles (the normal rows and the Showcase look).
- A logo too dark to see on the page (a black wordmark, say) is drawn white instead. Needs your TMDB key; without one, or if TMDB has no logo, the row just has its title as before.
- The logo is only used when TMDB names the network as expected, so a wrong network id shows nothing rather than another service's logo.
- Not tried on a real TV; it only builds here, and I couldn't see the actual logo images. Worth a look: logo size and spacing next to the title, and whether any logo comes out white or too faint.

## 0.99.86

**Autoplay looks across every add-on for the best quality, and the Live TV preview fits its rounded box.**

- Autoplay took the first add-on's answer as soon as it came in, and the list put your add-on order before quality, so a slower add-on's 4K could lose to a 1080p. Now, when the first answer has no 4K, autoplay waits up to 6 seconds (or until every add-on is in), then takes the best source across all of them. Your add-on order only decides between equals. This is with Best first on; with it off, autoplay still takes the first playable source.
- Unchanged: same source as last time, a ready (cached) source ahead of one that needs downloading, your Quality limit and your HDR choice. Background preparing now picks the same source autoplay will.
- The corner preview (Live TV and the Guide) now sits a few dp inside its rounded box, with the box's black around it, instead of having its corners painted over in 0.99.85. It fits whatever is behind the box.
- Not tried on a real TV; it only builds here. Worth a look: a title where an add-on answers slowly with 4K, and the preview's edges on Live TV and the Guide.

## 0.99.85

**Live TV: full screen from the preview carries on with the same stream, and the preview is lighter on the box.**

- Pressing OK on the corner preview (Live TV or the Guide) used to drop the channel and reconnect it through the rolling copy, then wait for its first piece. It now carries on with the same stream, with no reconnect and no wait. Going back to the list doesn't reconnect either.
- Pause and rewind for a channel that came from the preview: the copy that makes them possible now starts when you press Pause (the picture stops, with a short load the first time), so there is nothing to rewind to before that. Channels started straight in full screen (previews off, or changing channel in the player) still keep the last five minutes from the start.
- The corner preview now uses the same video surface as full screen. It was a kind that makes the whole page redraw on every frame, which a slow box feels. Its corners are painted round instead of clipped.
- Not tried on a real TV; it only builds here. Worth a look: OK on the preview, the first Pause in full screen, the preview's corners on Live TV and the Guide, and the preview with the category list sliding over it.

## 0.99.84

**Top 10 posters: a plain number in the top-left corner instead of the ribbon.**

- The ribbon is gone. Top 10 posters, in the normal rows and the showcase rows, now show the place as a white number in the top-left corner with a strong drop shadow, so it reads on bright posters too. It's a little smaller than the number on the wide cards.
- Wide Top 10 cards are unchanged: small number on the left, logo bottom right.
- Not tried on a real TV; it only builds here. The number's size and shadow are the parts most worth a look.

## 0.99.83

**Wide Top 10 cards are back to how they were, with the logo bottom right.**

- 0.99.82 also put the ribbon on wide Top 10 cards, which it shouldn't have. Wide cards have their small number on the left again; the ribbon is only on posters.
- The title's logo now sits in the bottom right of wide Top 10 cards, out of the number's way. If the add-on didn't give one, Axon looks one up, and falls back to the name. It's a little bigger than the old small title.
- Not tried on a real TV; it only builds here. The logo's size on wide cards is the part most worth a look.

## 0.99.82

**Top 10 gets a ribbon, and wide Top 10 cards get logos.**

- The big outlined number beside each Top 10 poster is replaced by a flat ribbon hanging from the card's top-left corner. Number one's ribbon takes your colour; the others are the page colour. Posters are no longer pushed over to make room for a number, so more fit on screen. It's the same in Home rows, the Showcase look and wide rows.
- Wide Top 10 cards now show the title's logo at the bottom left, full size like other wide cards. If the add-on didn't give one, Axon looks one up, and falls back to the name.
- Not tried on a real TV; it only builds here. The ribbon's size and how the logos sit on wide cards are the parts most worth a look.

## 0.99.81

**Library's Unwatched filter now fits the screen.**

- The Unwatched or Everything pair was too wide for the row, so "Unwatched" wrapped and Everything squeezed out. It's now one Unwatched chip beside the tabs: lit shows only what you haven't watched, unlit shows everything. It still opens lit. Sort moves to the right end of the row.
- If the filter leaves nothing, the page now says to switch off Unwatched.
- Not tried on a real TV; it only builds here. The Library row of controls is the part to check.

## 0.99.80

**Library shows what you haven't watched, and Home gets a Watch later row.**

- **Library opens on All, showing only what you haven't watched.** A new Unwatched or Everything switch sits beside Sort and works with every tab (unwatched Films, unwatched Loved and so on). "Unwatched" means never played in Axon: a title watched in another app still counts as unwatched. If the filter leaves nothing, the page says so and points you to Everything.
- **The tabs are in a new order: All, Films, Series, Loved.**
- To make room, the sort choices are shorter (Added, A–Z, Year, Watched) and Rate films moved up beside your month on Axon.
- **Home's "Your library" row is now "Watch later":** only the titles you saved and haven't played, the ones waiting longest first. It hides itself when there's nothing left. It's still moved or switched off from Home layout like any row.
- Not tried on a real TV; it only builds here. The new Library row of controls is the part most worth a look, since I couldn't see how it fits on your screen.

## 0.99.79

**A video button on Now Playing, a centred player over deep moving colours, and a Deep shade for Cinema.**

- **A video button** at the end of Now Playing's round buttons. It turns off every background video on the player (the song's own, the artist clips and a video from your add-on) and the colours take over. It stays off across songs and restarts until you press it again. It only shows when there's a video to switch: Settings, Music, Music videos isn't Off, or the song brings its own.
- **With no video behind the page, the colours are deeper and move more.** They're the cover's colours made richer and darker, drifting further and a little faster. Performance mode still holds them still.
- **Ten seconds in, the player steps away.** You start on the regular player. After ten seconds, with no video behind it, the buttons and details fade and only the cover stays in the middle, with the seek bar under it, then the song's name, its quality tag and the artist, all centred. Any arrow or OK press brings the regular player back (that first press only wakes it), and ten quiet seconds send it away again. With a video behind the page, it's still the bottom strip. It doesn't happen while paused, with the lyrics open, or with the queue or info open.
- **Cinema Shade: Normal or Deep** (Settings, Appearance, Style, under Colour). Deep keeps each colour's hue but makes it richer and darker: Cobalt in Deep is a deep navy, Emerald a deep green. The colour picker's swatches show the shade you've chosen. Deep is a little dimmer on the black page by design.
- Not tried on a real TV; it only builds here. How deep the colours should go is a guess, so tell me if Deep is too dim or the gradient too busy.

## 0.99.78

**Up next cards keep a picture, and new installs start in Brass.**

- **A card is never left with only its logo.** Up next and Continue watching cards try the episode's still, then the show's wide artwork, then its poster, moving on if one won't load. Before, a still that failed (an episode just out, or not out yet) left a dark card with the logo on it.
- **New installs start in Cinema, lit in Brass** instead of Sage. Installs that already exist are untouched.
- Not tried on a real TV; it only builds here. If a still loads but is itself blank, this won't help, and the Up next cards would need to use the show's artwork first.

## 0.99.77

**A fresh install starts in Cinema and Sage, and the sidebar no longer squashes Settings.**

- **New installs start in Cinema, lit in Sage**, with the Billboard header on Home and on title pages (Cinema's own, as the header settings stay on Automatic). It's saved at the first launch, so updates keep it. Installs that already exist are untouched: nothing you've chosen changes.
- **Settings is no longer squashed while music is playing.** The Now Playing cover in the sidebar is one more row, which used up the room. If the sidebar wouldn't fit, its rows and gaps now shrink evenly (to four fifths at the least), so Settings keeps its full size. Nothing is hidden.
- Not tried on a real TV; it only builds here. The most the sidebar will shrink is a guess, and I couldn't see your TV's screen height.

## 0.99.76

**Lyrics back as they were, Latest releases sturdier, and Down at the bottom stays put.**

- **Lyrics are back to how they were.** They no longer drop the cover and buttons into the bottom strip. With the lyrics open, any arrow or OK press now brings up the bar and buttons (that first press only wakes them, it isn't used on them). Up from the bar still sends them away. The strip over a music video only happens on the normal player now.
- **Latest releases: asked again and backed up.** If Deezer gives nothing, Axon asks once more a moment later. It no longer drops releases dated after the box's own clock. If there's still nothing, the row is built from the albums and singles the artist's page already has, newest year first (no exact dates or "New" tag, and EPs are labelled Single).
- **Down at the bottom of an artist, album or playlist page stays where it is** instead of jumping back to the top.
- Not tried on a real TV; it only builds here. The cause of Latest releases being empty isn't confirmed, since Deezer can't be reached while building, so if it's still empty, the fallback row should at least show.

## 0.99.75

**Artist pages show what's new, and the lyrics step down with the player.**

- **Latest releases beside Popular.** The artist's songs stay on the left; their six newest releases (albums, singles and EPs, newest first) sit beside them in two columns, each with its type and date, and a white "New" tag on anything out in the last month. Right goes across to them, Left comes back. If an artist has no release dates, Popular keeps the whole width as before.
- **Albums and Singles & EPs are separate rows.** Singles and EPs no longer sit mixed in with the albums.
- **A Features row** of songs the artist guests on, found by searching YouTube Music. It's a best guess: search results are ordered by relevance, so some will be missing and an odd one may slip in.
- **Removed the Videos row** from artist pages. The artist's clip still plays quietly behind the page.
- **Lyrics step down too.** With the lyrics open, the cover and buttons drop into the bottom strip after ten seconds, the lyrics stay where they are, and the video dims a little less so they stay readable. Any arrow or OK press brings the buttons back, like pressing Down does.
- The releases come from Deezer and the features from YouTube Music, neither of which could be reached while building, and nothing has been tried on a real TV; it only builds here. How the two columns take focus is the part most worth checking first.

## 0.99.74

**Now Playing steps down so the video shows, and the video button is gone.**

- **The player goes down into a strip.** Ten seconds into a song playing over its music video, the cover and the buttons slide down into a slim strip along the bottom: a small cover, the song and artist, the quality tag (Lossless and so on) and a thin progress line with the time played and the song's length. The video's dimming eases off at the same time.
- **A press brings it back.** Press an arrow or OK and the full player returns. That first press only wakes it, so it doesn't also press a button. After ten quiet seconds it goes down again. The remote's play/pause key still works straight away, and Back leaves Now Playing as before.
- It only happens while a song is playing over a video: not while paused, with the lyrics open, or with the queue or stream info open, and not when the page is only the cover's colours. A new song starts with the full player up for ten seconds.
- **Removed the video button** from Now Playing's row of buttons (it only played previews). The Videos row on an artist's page is unchanged.
- **Removed the "From YouTube Music, Nebula" line** under the Music tabs. With no music source switched on, the line that says how to add one is still there.
- Not tried on a real TV; it only builds here. The strip's size, the ten seconds and how far the dimming eases off are first guesses to tune.

## 0.99.73

**Restore from a link, and the code sharing is gone.**

- **Restore from a link** (Settings → Backup, and the phone page): paste the link to a backup file on Google Drive or Dropbox (shared with "anyone with the link"), type the passphrase, and the TV fetches the file and restores from it. Drive and Dropbox share links are turned into direct downloads; any other link that goes straight to the file works too. If a link opens a web page instead of the file, Axon says so.
- To set up someone else's TV: Make a copy for someone else (as before, a file without your sign-ins, watch history, profiles or IPTV playlists), put the file on Drive or Dropbox, and send them the link and the passphrase.
- Removed: Share a copy with a code and Restore from a code (0.99.70 to 0.99.72). The free file hosts they relied on didn't work.
- Not tried on a real TV, and not tried against Google Drive or Dropbox (it only builds here).

## 0.99.72

**Sharing with a code: a second file host as a fallback.**

- **Share a copy with a code** now tries Litterbox first (code like `B57Y2B-7K2PQ-9XMNR`, kept 72 hours) and, if that refuses, tfLink (a longer code starting `T-`, kept 7 days). Paste the long one rather than typing it.
- **Restore from a code** understands both kinds.
- If both hosts refuse, the message says what each one answered, with the web page styling stripped out.
- Not tried against the real hosts or on a TV; it only builds here. The file route (Make a copy for someone else as a file) still works either way.

## 0.99.71

**Sharing with a code: gentler upload, clearer errors.**

- The upload to the file host no longer labels the file with a type, matching how other apps talk to it, after the host answered 500 to the first version.
- If the host still refuses, the message now includes what the host said, so it's clear why.
- Not tried against the real host or on a TV; it only builds here. The file route (Make a copy for someone else as a file) still works either way.

## 0.99.70

**Share a copy with a code, instead of a file.**

- **Backup → Share a copy with a code** (also on the phone page, under Backup): makes the same copy for someone else as 0.99.69 (add-ons, catalogues, Home layout, settings and keys; no IPTV playlists, sign-ins, watch history or profiles), locks it with a random secret, and gives you a code like `B57Y2B-7K2PQ-9XMNR` to send them. No file to save or pick.
- **Restore from a code** (Settings → Backup, or the phone page on their TV): type the code and the TV fetches the copy and sets itself up.
- How it works: the locked copy is uploaded to Litterbox, a free temporary file host, which keeps it for 72 hours. The host only ever holds the locked file, and the code is the only way to open it, so send it only to the person it's for. The file route from 0.99.69 is still there if the host is down.
- Not tried on a real TV, and not tried against the real file host (it only builds here, and the host can't be reached from where this was made). If the code doesn't work, Axon says why, and the file route still does.

## 0.99.69

**Make a copy for someone else.**

- **Backup → Make a copy for someone else** (also on the phone page, under Backup): a passphrase-locked file that sets up another TV the way yours is, with her own fresh start. It keeps your add-ons and catalogues, Home layout, collections, settings and keys (TorBox, TMDB, debrid and so on).
- It leaves out: your IPTV playlists and their logins, your Simkl, Stremio and Nuvio sign-ins, Continue watching, watched, My list, favourites, your stats and Your year, music history and likes, and your profiles (she gets one blank profile to name and style herself).
- She restores it from Settings → Backup (Choose a backup file, or Restore from your phone), or from the phone page on her own TV.
- Restoring one of these copies on a TV that already has your own setup asks first, and says it will replace everything with a blank profile.
- Your keys do go across (TorBox is your account), so only share it with someone you trust.
- Not tried on a real TV; it only builds here.

## 0.99.68

**Profile pictures, and a more vibrant TV banner.**

- **Profile pictures:** 24 pictures drawn in the app, in three groups: Futuristic (mech, hologram, drone eye, neon mask, chip, hex core, equaliser, cube), Creatures (wolf, owl, cat, panda, fox, bear, bunny, dino) and Space and cinema (planet, portal, popcorn, film reel, rocket, constellation, clapperboard, 3D glasses). In the profile editor, the new Picture row opens the picker. The letter on a colour is still there at the bottom of the picker.
- Existing profiles keep their letter until you pick a picture. A new profile starts with a random one. Kids profiles only have the creatures; turning Kids on swaps a picture from another group for a creature.
- Pictures show everywhere the profile does: Who's watching, the sidebar, the top bar and the "getting ready" screen.
- **TV banner:** the Axon banner on the Android TV launcher now has a livelier background (electric blue and hot pink glows) and stronger logo colours.
- Not tried on a real TV; it only builds here. The pictures are simple flat drawings made to match a sketch, so how they look at small sizes is unconfirmed. Profiles have a new picture setting in the database, added with a normal upgrade that keeps all your profiles.

## 0.99.67

**The profile picture beside the clock is gone.**

- The small profile picture next to the clock at the top right of Home, Discover and Picks is removed. Your profile is still in the sidebar (press it to switch profile), and in the top bar in the Showcase look.
- Not tried on a real TV; it only builds here.

## 0.99.66

**Fix: Search crashed when two add-ons shared a name.**

- Searching could crash the app when the same add-on was installed twice with different links (AIOMetadata, say): both gave a results row with the same internal label, and the list couldn't tell them apart. Each results row now has its own label, so the add-on just shows twice.
- A title repeated inside one row of results, or by a later page of a Home catalogue, no longer risks the same crash; repeats are dropped.
- Not tried on a real TV; it only builds here, and I couldn't reproduce the crash without your add-ons.

## 0.99.65

**Music: crossfade, Daily Mixes, new releases from your artists, Music Wrapped, and a tidier Home.**

- **Crossfade** (Settings, Music): Off, 3, 6 or 10 seconds. The end of a song fades out while the next fades in. It's Off by default, because it plays two songs at once for a moment and a weak box may stutter. It only blends when the next song's link is ready already; otherwise the songs follow each other as before. Skipping a song cancels the fade.
- **Daily Mixes**: three mixes on Music Home, each built round a few of the artists you play and like most, with a different order each day. They need a few artists in your history first, and use Deezer for the songs like theirs.
- **New from artists you like**: a row of albums released in the last six months by your top artists (from Deezer).
- **Music Wrapped**: Axon now keeps a count of the songs you play, a month at a time. Once there's enough, a "Your music" row shows "Your <month>" (this month after 5 plays, last month after 10) and, in December and January, "Your <year>". Each opens your most played songs, with plays, different songs, minutes and top artists. It starts counting from this update, so the first one will be thin. Minutes are estimated from song length times plays.
- **Top banner** on Music Home: the black box behind the picture is gone. The art fades out into the page on every side.
- **Customise this page** (bottom of Music Home): OK on a row shows or hides it, including the top banner and "Jump back in". Saved per profile.
- Not tried on a real TV yet; it only builds here. The Daily Mixes and new-releases rows rely on Deezer, which can't be reached from here, so those are untested too.

## 0.99.64


**Search and Settings buttons gone from the top; Up goes to the mini player.**

- The Search and Settings buttons beside the clock are removed (on Home, and on Movies and Series, which share them). Both are still in the sidebar. The clock and your profile picture stay, and so does the "Your month" button when there is one.
- Up from the top row of Home (Continue watching) now goes to the mini player's play/pause button while music is playing, then Left and Right move along the bar. Down goes back to the first row. With no music playing, Up goes to the "Your month" button if it's there, else it stays put.
- Not tried on a real TV yet; it only builds here.

## 0.99.63

**Now Playing: clearer video, a cleaner cover.**

- The colour laid over the music video is darker and about half as solid, so the video's own blacks and contrast show through instead of a hazy, washed-out veil. The song's colour is still strongest at the top left and along the bottom, and the left edge still fades into the page.
- The gold line round the cover is gone. In its place the cover has two shadows, a wide soft one and a tight dark one, so it lifts off the video.
- The title and artist are a step smaller.
- Not tried on a real TV yet; it only builds here.

## 0.99.62

**The mini player, moved and restyled.**

- It now sits in the top right: on Home beside the clock, and on the Music page in the header row to the right of the tabs. It no longer takes a row of its own, so nothing on the page moves down.
- No outline any more: a small flat bar in a dark shade of the song's colour, with the cover, the song, play or pause, next and stop.
- On Home, Left from the Search button reaches it, and Down goes to the first row. On Music, Right from the last tab reaches it.
- Showcase (which has no header on Home) keeps the slim bar above the page, in the new colour.
- Not tried on a real TV yet; it only builds here.

## 0.99.61

**Now Playing, redesigned.**

- The cover is about half the height now (it was nearly the whole page), so the music video shows round it. In Cinema it has sharp corners and a fine gold edge.
- The right side is narrower and centred: "Now playing", the title in the cinema lettering, the artist and album, the quality tag, a thin gold progress bar, then the play buttons with pause right under the middle of the bar, previous and next either side, and stop at the far end of the same row.
- The row of buttons (like, lyrics, queue, video, radio, info) is now under the play buttons instead of above the bar. What plays next is under that.
- Lyrics are centred in the same column. Down brings the bar, play buttons and the row of buttons; Up from the bar sends them away again; Up from the lyrics goes to the artist.
- Not tried on a real TV yet; it only builds here.

## 0.99.60

**Fix: the lyrics page could get stuck.**

- With the lyrics open, Down brought up the bar and play buttons, which then vanished and left nothing selected, so only Back worked. The bar and the row of buttons now step aside only when you press back towards the lyrics (Up from the bar, Down from the buttons), not when focus moves for any other reason. And if focus is ever lost on Now Playing, it goes straight back to where you were (the play button, the lyrics or the row of buttons), so the page can't be left with nothing selected.
- Not tried on a real TV yet; it only builds here.

## 0.99.59

**A mini player on Home and Music.**

- **What's playing, always in reach.** While a song plays, a slim bar sits at the top of Home and the Music page with the cover and song, play/pause, next and stop. OK on the song opens Now Playing. It never grabs focus by itself: press Up from the top of the page to reach it, and Down to go back. It goes away when nothing is playing or when you stop the music from it.
- Not tried on a real TV yet; it only builds here.

## 0.99.58

**Music: a Cinema redesign of Home, likes that shape your mixes, lyrics controls, and a softer video overlay.**

- **Lyrics keep the whole page.** With the lyrics open, press Down for the bar and play buttons, or Up for the row of buttons (like, queue, lyrics, video, radio, info, stop). Each steps aside again when you move off it. The lyrics stay on screen throughout.
- **Music Home, redesigned for Cinema.** A billboard banner at the top (the song you were last on, with your Mix beside it), gold capital headings and Cinzel lettering in the Cinema look (the other looks keep their plain headings), and smaller cards so more fit on screen. Your own rows come first: Made for you, Recently played, Because you liked a song, Your liked songs, Your artists, Rediscover your likes, then Moods (Chill, Workout, Party, Focus) and the charts.
- **Likes now count.** A liked song weighs as much as three plays when Axon works out your favourite artists, so Your Mix, Discover and the artist mixes follow your likes. There is a new Liked Mix, and the Liked songs page has Liked Mix, Sort (newest, A to Z, artist) and Save as playlist.
- **Music videos no longer sit in a box.** The dark ring round all four edges is gone. The video now runs off the top and right of the screen and only a light fade comes in from the left and the bottom. The song-colour tint is unchanged.
- Not tried on a real TV yet; it only builds here. Mood tiles and "Because you liked" rely on Deezer, which I can't reach from here.

## 0.99.57

**Two Music fixes.**

- **Now Playing no longer vanishes after Home.** The music player used to belong to the screen, so a second copy of the app screen (opened again after pressing Home) started with an empty player while the first kept playing the music out of reach. The player now belongs to the app: the screen you come back to picks up the same song and queue. Axon also opens as a single copy now. Leaving with Back still ends the music, as before; Home leaves it playing.
- **Picking a search suggestion no longer sends focus to the sidebar.** The suggestion you were on was replaced as the new results loaded, leaving focus on nothing. Focus now moves to the keyboard at once, then on to the first song when the results arrive (it stays on the keyboard if there are no songs).
- Not tried on a real TV yet; it only builds here.

## 0.99.56

**Music videos: YouTube refusals handled, much dimmer, and lighter on the box.**

- **YouTube is refusing Axon** (your test showed "confirm you're not a bot", which is YouTube blocking the request, probably by network). Axon now notices. While it lasts, Apple's previews come first: in the Videos row on artist pages, behind Now Playing, and on the Watch button. A YouTube video that can't play falls back to an Apple preview (of that video, or else of the artist) instead of a message.
- **Settings says so.** Music video quality shows when YouTube is refusing, and the end of Test music videos says it plainly.
- **Other ways of asking YouTube.** When the first way is refused, three more are tried one after another (experimental: they may be refused too). If one works, it is asked first for half an hour. The ten-minute pause only starts when all of them are refused.
- **Dimmed a lot more.** Videos behind Now Playing and artist pages are now about 75 to 90% dark (they were 60 to 80%).
- **Lighter overlay.** The song-colour gradient, the dimming and the soft edges are painted once into one small picture and drawn as a single layer, instead of several see-through layers over the video.
- **Less redrawing on Now Playing.** The clock and progress bar update on their own, and the lyrics only redraw when the line changes, rather than the whole screen redrawing four times a second.
- Not tried on a real TV yet; it only builds here. The extra YouTube routes and the smoothness gain are best guesses.

## 0.99.55

**Two player fixes.**

- **Next episode starts at the beginning.** Pressing Next (or the automatic next episode) kept the last episode's "start at X%" from a synced position, so the new episode began part-way in. Nothing from the last episode now carries over: the start percentage, sources that failed for it, and its retry count.
- **No more Stream info flash.** Picking a subtitle (or sound) closed the side panel, and while it slid away it briefly showed Stream info. It now keeps showing the panel that was open. Fixed in the film player and the live TV player.
- Not tried on a real TV yet; it only builds here.

## 0.99.54

**Now Playing: the song's colour over the video, and lighter on the box.**

- **Song-colour gradient.** The video behind Now Playing is no longer dimmed with plain black. It gets the song's artwork colour laid over it the way movie details tints its trailer: deepest at the top left, easing off across the picture, with a deeper band along the bottom behind the controls.
- **Smoother.** While a video plays behind Now Playing, the slowly drifting colour background (hidden behind the video anyway) stops redrawing on every frame, which should help a weak box. It starts drifting again when there's no video.
- Artist pages keep their black dimming for now.
- Not tried on a real TV yet; it only builds here, and the smoothness gain is my best guess at the cause.

## 0.99.53

**Music videos: sharper picture option and soft edges.**

- **Settings, Music video quality** (drop-down, under Music videos): *Light* (as before: Apple's small preview clips, small YouTube), *Sharp* (the song's real video from YouTube at 720p) or *Sharpest* (1080p). With Sharp or Sharpest the YouTube video comes first on Now Playing and artist pages, and Apple's preview is the fallback. Light stays the default, since the box is weak; switch back if Music stutters.
- **If YouTube won't give a song's video** (it goes quiet now and then), Apple's preview of it is shown instead of nothing.
- **Soft edges.** The video behind Now Playing and artist pages now melts into the page at its edges, instead of stopping in a hard line. The dimming behind the text is the same as before.
- Not tried on a real TV yet; it only builds here.

## 0.99.52

**Music videos: Apple's previews behind songs, a fix for black screens, and a better test.**

- **Apple music-video previews.** Behind Now Playing, a short silent loop of the song's official video from Apple (free, no key). It is a plain small file, so much lighter on a weak box than a YouTube stream. If Apple has none, the song's full video from YouTube is used as before; with artist clips on, a clip of the artist fills in.
- **Artist pages**: the clip behind the page and the Videos row use Apple's previews when YouTube has nothing, so artists opened through Nebula get videos too.
- **No more black screen.** If a music video can't play, a message says why (with what YouTube answered) instead of black. Music videos no longer fall back to YouTube's web player, which refuses most of them; if the full video won't play (or shows nothing for 20 seconds), the Apple preview plays instead.
- **YouTube Music lookups fixed from your test**: the song's video is now asked for the way its own web page does (the Song / Video switch), and an artist's Videos row takes only its Videos shelf (it was picking up songs and other artists' items).
- **Test music videos** now also tries the actual picture of a video (and says whether the files download) and checks Apple's previews, step by step.
- Not tried on a real TV yet; it only builds here, and Apple's coverage and the YouTube change are unverified against the live services.

## 0.99.51

**Music: Videos on every artist page, a music video test, and a Now playing tab.**

- **Now playing tab** at the top of Music (after Library), shown while something is playing. OK opens Now Playing full screen.
- **Videos row on every artist page.** It was only on YouTube Music's own artist pages, so artists opened through Nebula never had it. Their videos are now found on YouTube by name, and the looping clip behind the page uses the same lookup.
- **Music videos no longer need YouTube Music switched on in Music**: the video lookups (behind Now Playing, artist videos) work either way.
- **Settings, Tools, Test music videos** looks a well-known song up on YouTube Music, finds its video and its artist's videos, and says which step stopped if one does. If videos still don't show, run it and send me what it says.
- The question asked of YouTube Music for a song's video and radio now carries the two extra fields its own web page sends.
- Not tried on a real TV yet; it only builds here.

## 0.99.50

**Music: videos, a radio fix, a lyrics fix and a drawn mic key.**

- **Lyrics screen no longer sticks.** Opening Now Playing with the lyrics already on (they carry over from the last song) used to leave focus on a hidden button, so nothing but Back worked. It now starts on the Lyrics button: OK turns them off, Down brings the controls back.
- **Radio from a song** now asks YouTube Music for that song's own radio first. If that gives nothing it tries Deezer (which now waits and asks again when it says "too many requests", and tries the first name of "A & B"), then falls back to songs by the same artist, so it shouldn't come up empty. The same last-resort songs apply to an artist's radio.
- **Search keyboard:** the microphone key (and delete) are drawn icons, white on the focused key, instead of emoji.
- **Music videos** (Settings, Add-ons, YouTube Music, Music videos: Off / Song videos / Song videos and artist clips; the last is the default):
  - The song's own music video plays silent and dimmed behind Now Playing, kept in time with the song. It's small (480p, 360p on a 2 GB box) and only the picture is downloaded. With artist clips on, a song with no video gets a looping clip of the artist instead.
  - A muted clip of the artist loops behind the artist page.
  - **Videos** row on artist pages, and a video button on Now Playing: OK watches the video full screen with sound (OK pauses, left and right skip 10 s, Back closes). The music pauses meanwhile and carries on after.
- Not tried on a real TV yet; it only builds here. YouTube Music's radio and its music-video lookup haven't been checked against the live service either, so if either finds nothing, tell me what you see.

## 0.99.49

**Playlists now live in Live TV; hold Back to go full screen.**

- **Playlists moved into Live TV** as a fourth tab (Channels, TV guide, Sports, Playlists). Adding a playlist (on your phone, Xtream login, M3U link), refreshing, the guide link and removing are all there, and they're gone from Settings, which now opens on Add-ons. The phone page opens inside the tab (Back returns to the list). Hints that pointed at Settings now say Live TV, Playlists.
- **Hold Back in the channel list** to open the channel playing in the corner full screen. A short Back still goes to the categories; with nothing playing, a hold is just Back.
- Not tried on a real TV yet; it only builds here.

## 0.99.48

**Live TV: a lighter corner preview (it lagged on 4K and HDR channels).**

- **No picture behind Live TV or the Guide.** The programme artwork (with its slow drift and colour picking) is gone; the theme's own glow stays.
- **The corner preview plays straight from the provider**, without the five-minute copy on disk. Going full screen reconnects the channel through the copy, so pause and rewind start then (a short pause on the way in, longer on an HDR channel). Back to the corner drops the copy again.
- Not tried on a real TV yet; it only builds here.

## 0.99.47

**Showcase look: polished, plus Continue watching, Top 10, spotlight rows and mood tiles.**
(Settings > Appearance > Look > Showcase. Not tried on a real TV yet; it only builds here.)

- **Black, plain.** The page is pure black with no colour washed over it. The top bar is black and fades out beneath.
- **Centred bar.** Home, Live TV, Music and More sit in the middle; who's watching and Search are on the left, the logo on the right. More opens a small dark menu under its tab (Discover, Picks, Library, Collections, Settings).
- **Bigger cards.** Posters are bigger, and the card you're on opens wider (about 430 by 240) with a larger logo. The facts and synopsis under the row are larger, the header is taller with a bigger logo, and the card opens with softer motion.
- **Continue watching** uses the same cards, with a progress bar, "S1 E6 · Episode name" and the time left under the row. **Up next** shows a tag on the card ("New episode", the date).
- **Top 10** has big outlined numbers beside the posters, the card you're on opens, and the info line shows "No. 3 in ...".
- **Spotlight rows.** The seasonal row and your collections have their title, a line about them and Explore all on the left, with the cards beside it.
- **Browse by mood.** A row of flat dark tiles (Feel-good, Edge of your seat, Mind-bending and so on) after the first rows; OK opens everything that fits. Needs the film database key, and isn't shown in kids profiles.

## 0.99.46

- New look: Showcase (Settings, Appearance, Look). The sidebar becomes a bar across the top: your profile, Search, then Home, Live TV and Music, and More, a drop-down with Discover, Picks, Library, Collections and Settings. The bar takes the colour of the title you're on. Up from the top of a page reaches it, Down goes back to the page, and Back goes to it too.
- Showcase Home opens with a wide rounded header: a featured title (a different one each day, from your first catalogue) with its logo, year, rating, genres and synopsis, and Play and More info buttons, with the first row peeking in underneath. For now both buttons open the title's page, where you pick a source.
- Showcase rows: the card you're on opens up into a wide card at the front of its row (the others stay posters), showing the title's backdrop and logo. After the usual wait (your Trailers settings) its trailer plays inside the card, never cropped or zoomed. Under the row, the title's year, runtime, genres, rating and synopsis. Rows glide so the one you're on sits just under the bar. Top 10 rows, wide rows, Continue watching and Sports keep their usual cards for now.
- Other looks are unchanged.

## 0.99.45

- Fixed a crash when opening Live TV: if the channel list reloaded at the wrong moment while Axon was picking the channel to focus, it closed with "Illegal attempt to access index 0". It now just waits for the list. The same lookup in the guide and the Live player's channel list is safe too.
- Smart categories are gone (Sport, News, Movies, Kids, Documentaries, Music, 4K, HD and up). The Playlist and Country lists stay. Axon no longer works out subjects or picture quality for channels, which also makes importing a big playlist lighter.
- Big playlists, Live TV: a playlist's channels in number order (the normal list) now come straight from an index instead of being sorted every time, which matters most with tens of thousands of channels (in a 120,000-channel test the far end of the list went from about 360 ms to about 30 ms, and the first page from about 40 ms to 1 ms). The count and zapping lists use it too.
- Big playlists, around the app: the guide is read at background priority so it competes less with the screen, and it no longer reads titles, descriptions and pictures for programmes that are days away or belong to channels you don't have. The database is set to keep lists readable while a guide or playlist update is writing (some TV boxes were being put in a mode where every write held the lists up).

## 0.99.44

- Live TV: a Playlist list and a Country list above the categories. Playlist is one of yours, or All playlists to browse every channel together (one playlist after the other). Country is All countries or only one, such as UK only: Axon reads where a channel is from by its name and group ("UK| BBC One", "[UK] Sky Sports", a group called United Kingdom) and by well-known UK channels. The Country list shows what it found, the UK first, with counts, and appears once there is something to choose. The categories, their counts, the channel list, the guide and zapping all follow what you chose. Favourites and Recently watched are your own lists and always show everything.
- Smart categories, under All channels: Sport, News, Movies, Kids, Documentaries, Music, 4K and HD and up. Axon makes them up from the channel names (and the group when a name doesn't say), with counts. Only ones with channels show. With UK only chosen, Sport is UK sport. The playlist's own categories follow under a Categories heading.
- Channels are read once in the background after this update. New playlist refreshes tag channels as they come in.

## 0.99.43

- Live TV player, redesigned to sit with the film player: the bar has its times on the same line (how far back it reaches on the left, LIVE or how far behind on the right), and the programme, the bar and the buttons now sit close together as one block. The buttons use the film player's ring in your theme's colours, with a slightly bigger play/pause. LIVE is a badge in the theme's accent, FHD, HDR and the frame rate are outlined in the theme's colours and sound in white. The channel name is a step smaller, with a smaller logo and programme picture.
- The frame-rate badge is now on Live TV only (not the film player). Live channels rarely say their own frame rate, so it's measured from the picture itself: it appears a second or two after a channel starts (25 FPS, 50 FPS, 29.97 FPS and so on), and shows in Stream info as measured.
- Sports: a tab row for the sports you follow (All, Football, UFC, Boxing), shown when you follow more than one. The big panel, the days, the fights and the tables all follow the tab.
- Sports: the big panel is a slider of everything on right now (your teams first, then fight nights on your channels, then the rest). Left and Right move between them, with dots and "2 of 3" in the corner; OK plays the one showing. With nothing on, it shows the next big match as before. The "Live now" row is gone, as those are in the panel.
- Tabs (Channels, TV guide, Sports, and the other tab bars): one highlight glides to the tab you're on and fills it edge to edge, in the Look's own corners so the highlight and the bar always match.

## 0.99.42

- Sports: the match and fight cards are Home's split-colour cards, a little bigger (224 wide instead of 300), with finished fights showing their result. The big panel at the top is shorter, with smaller crests and score. Scorers are shown on the big panel only, not on every card.
- Sports: moving down into a row lands on its first card, or the one you were last on, instead of the second.
- Live TV player: one bar. When the seek or timeshift bar is showing, the programme's own progress line is left out (the programme's times stay beside its title). The picture and sound details (HDR, frame rate, sound) are badges beside FHD instead of a line of text under it, so the whole thing is shorter and sits lower.
- A frame-rate badge (24 FPS, 23.976 FPS, 25 FPS, 60 FPS) beside 4K, Dolby Vision and the other badges in the film player and the Live TV player.

## 0.99.41

- Live TV opens on the categories, on the one you were last in (it isn't opened, so the channel list stays as it was; OK or Right goes into it). Before, it jumped straight into the channel list. Coming back from a full-screen channel still lands on the channel you were watching. With previews on, the channel you were on still starts playing in the preview.

## 0.99.40

- Poster URL: posters now come from a link with the title's IMDb number in it, Better Posters (btttr.cc, plain posters with no tags) by default. Settings, Appearance, Card style: switch it on or off, and change the link on your phone (Phone setup, Accounts, Posters): paste any link with {imdb_id} where the number goes, or leave it empty to go back to the default.
- Titles without an IMDb number, and any poster that won't load, fall back to the plain poster (if Clean posters is on) and then the add-on's own.

## 0.99.39

- Settings, System, "Updating another way": shows Axon's Downloader code (6896690) instead of the whole link.

## 0.99.38

- Cinema: the sidebar opens narrower (its small capitals need less room).

## 0.99.37

- Cinema: the outline around the card you're on is the colour you picked (and so is its pulsing glow, if on). Focused rows, buttons and lists stay warm white.
- Bold streaming: the card outline is its red instead of white, and the sidebar is smaller (lettering, icons, marker and spacing).
- Home headers: the synopsis is in smaller lettering so more of it fits (four lines in Classic and Poster stage, five in Billboard).

## 0.99.36

- Each look keeps its own Card style and Focus settings: what you choose in Cinema stays in Cinema, and Axon keeps yours. Each starts from the look's own style (Cinema: glossy cards, square corners).
- Settings a look brings itself are hidden while you're on it (True black, Title lettering, Glow strength, Colour from artwork) instead of doing nothing.
- New card options: Gloss style (Soft, Glass edge, Sheen: a streak of light across the card you land on), Gloss strength, Film grain, Focus zoom, Lift and shadow (switchable now), Spotlight (the other cards dim). Performance mode turns off Sheen, Spotlight and grain.
- Clean posters (on): every film and series uses its plain poster, so cards from add-ons that print ratings or labels on theirs match the rest. The add-on's poster is used if the plain one won't load.
- Cinema's pulsing glow, if you turn it on, is its warm white too.

## 0.99.35

- Cinema: 32 colours instead of 6, grouped as metals, reds and pinks, warm, greens, blues and purples (Champagne, Brass, Bronze, Copper, Platinum, Ruby, Scarlet, Coral, Blush, Magenta, Amber, Tangerine, Saffron, Honey, Jade, Mint, Sage, Olive, Cobalt, Ice, Teal, Turquoise, Amethyst, Violet, Lavender, Plum and the six from before).
- Each colour has a little preview box beside it in the list, and the Colour row shows the one you're on.
- Cinema's focus is Gold's warm white with every colour: the outline around cards and every focused box (settings, buttons, lists, the sidebar). The colour you pick lights the headings, lines, labels and highlights.

## 0.99.34

- Home: rows go one card further before they start sliding left (catalogs, Top 10, Continue watching, collections).
- Billboard header: "OK Details" is gone and the synopsis gets four lines instead of two.

## 0.99.33

- Dolby Vision profile 7 (Blu-ray remuxes) is converted to profile 8.1 as it plays, the way dovi_tool does it: the enhancement layer is dropped and each frame's Dolby Vision data is rewritten. Works for both minimal and full enhancement layer films, in MKV and MP4.
- Settings, Picture: "Convert Dolby Vision profile 7" (on by default).
- Stream info shows "Profile 7 (FEL or MEL), converted to 8.1" for these films.
- If a film's Dolby Vision data can't be read, it plays as it is.

## 0.99.32

**Smoother frame-rate matching**
- New setting under Match frame rate: Double rates (on). Films at 25 or 30 frames a second go on
  50 or 60 Hz, each frame shown twice: just as smooth, and many TVs handle it better than a true
  25 or 30 Hz. Films at 24 use 48 Hz if the TV has it, otherwise 23.976 or 24 as before.

**Fixed**
- Leaving a Dolby Vision or HDR film: the TV now drops out of Dolby Vision first, and the refresh
  rate is put back about two seconds later. Before, both could happen at once, which once left a
  TV on a blank screen until it was restarted.
- Dolby Vision is also let go of when a version stops working, when Axon is sent to the
  background, and when you pick a series from the suggestions at the end of a film.
- Sources: the highlighted source no longer grows huge. Tags stay on one line (any that don't fit
  are left off the end), "Ready on TorBox" is gone where the Ready tag already says it, and tags
  are readable on the highlighted row.
- The starting screen no longer says "Matching your TV to the film…".

**New**
- HDR setting: Prefer Dolby Vision and Prefer HDR. They put those versions above normal ones of
  the same quality. Ready links still come first, a lower quality never jumps above a higher one,
  and versions the box can't play or that often fail aren't lifted.
- Sources: a list of your add-ons on the left. Press Left to reach it; moving up and down shows
  each add-on's sources (with how many), and Right goes back to them. "All add-ons" is first.

## 0.99.31

**Fixed**
- Frame-rate matching picks the exact refresh rate: 23.976 Hz for a 23.976 film, not 24 Hz (which
  showed a frame twice about every 40 seconds, a small hitch). 24 Hz is only used when the TV has
  no 23.976.

**Stream info**
- New lines to track down stutter:
  - Dolby Vision: the profile (Profile 7 is a Blu-ray copy with two layers, the heavy one)
  - Video decoder: which decoder the box is using
  - Sound decoded by: your TV or amplifier, the box, or the box's processor (software)

## 0.99.30

**Smoother between episodes**
- With frame-rate matching set to "back when you stop" (or resolution matching on), the TV only
  goes back to its normal mode once you leave the player for the menus. Going straight on to the
  next episode or film no longer blanks the screen twice: at the same frame rate it doesn't blank at
  all, and at a different one the TV switches straight across, once.

## 0.99.29

**Smoother streaming**
- The next episode is got ready three minutes before the credits: its sources, its link, its first
  few seconds and its frame rate. Play now on Up next goes almost straight to the picture.
- No more reload just after a film starts. Subtitles that arrive late (OpenSubtitles can take a
  while) go into the Subtitles menu as "Arrived after the start". The film only reloads, for a
  moment, if you pick one. If you have subtitles set to come on by themselves, they still load
  straight away as before.
- Quicker skips. Left and Right (and the seek bar's steps) land on the nearest keyframe within
  2 seconds of the spot, so the picture shows straight away instead of first decoding its way to
  the exact frame. Skip intro, chapters and resuming stay exact.

## 0.99.28

**Fixed**
- The player bar no longer shows over the loading screen. The quick seek strip now comes up for
  4 seconds once the picture appears, not while the film is still loading.
- While a film is loading, only Back works (to leave). Other buttons can't open the controls or
  skip ahead before anything is playing.

**Faster while a film plays**
- Everything behind the player rests while a film or channel fills the screen:
  - the slow pan on the artwork, the December snow, the loading shimmer and the live-score dot
    stop, and pick up again when you come back
  - the focus glow holds steady instead of pulsing
- Background jobs wait until the film is over:
  - the TV guide refresh (the heaviest one)
  - the Simkl, Stremio and Nuvio syncs
  - the update check and the "On now" rows
  Any that came due run shortly after you finish. Simkl is still told when you start, pause and
  stop, so Nuvio stays in step.
- The pages behind stay ready, so Back to the details page is still instant.

## 0.99.27

**New**
- "How was it?" when you finish something:
  - A film: when the credits start, the "what to watch next" screen opens on "How was <film>?",
    with the remote on thumbs up. Pick thumbs down, thumbs up or the heart and the remote moves on
    to Play; Back or Down skips it. If that screen doesn't come up, it asks over the details page
    once the player closes.
  - A series: at the credits of each season's last episode, a small card asks "How's <series> so
    far?", above the Up next card when there's another season. Your rating so far is lit, so you
    can keep it or change it. Back closes just the card.
  - Each film is asked about once (never if you've already rated it), and each season once.

**Fixed**
- Up next: Left and Right move between Play now and Keep watching instead of skipping through the
  credits.

## 0.99.26

**Fixed**
- Scores: when there isn't room for every score card on one line (a film's story page with all
  five scores), the last ones move down to a second line instead of being squashed. The Letterboxd
  score was being squeezed into a thin strip, its logo gone and the number stacked one character per
  line. The cards are also a touch slimmer, so more fit on one line, and a score never breaks across lines.

## 0.99.25

**Changed**
- Opening a title is a plain fade again: the card no longer grows to fill the screen first.
- Scores: the audience score now has its popcorn logo and Metacritic its own logo, instead of
  "AUD" and "MC".

## 0.99.24

**Changed**
- The fine grain over the pages is gone.

## 0.99.23

**Changed**
- Proper icons: the buttons and menus that used typed symbols (+, ✓, ↺, ⋯, ✕, stars, arrows and
  the rest) now have drawn line icons in the same thin style as the sidebar, so they're crisp and
  the same size on every TV.
- Home and the details page: the logo, then the facts, then the story arrive one after another
  with a gentle rise, instead of all at once. Holding a direction to scroll quickly skips it.
- The card you're on lifts a touch, with a deeper soft shadow beneath it.
- The sidebar highlight glides from item to item as you move, instead of jumping.
- Gentle dark corners over the pages, like a cinema screen.
- Numbers keep a fixed width, so clocks, timers and counts no longer shuffle sideways as they change.
- Performance mode turns off the rise, the lift, the glide and the dark corners.

**Fixed**
- Skip intro and Skip recap: the ring now counts down the time the button stays, and only playing
  time counts, so pausing holds the button and its ring instead of the button vanishing early.
- Up next: the countdown line moves smoothly, holds while you pause, carries on (rather than
  starting again) if the episode ends part-way through it, and Keep watching always stops it.

**Behind the scenes**
- Updates build faster: the tests and the app now build side by side, with more memory.

## 0.99.22

**New**
- Screensaver: after 5 minutes with nothing pressed, the artwork from your library and Continue
  watching shows full screen, one picture after another with a slow crossfade (no zooming), with
  the title's logo and the time. Any button closes it, and that press doesn't do anything on the
  page underneath. It never comes on over a film, a channel, Now Playing or a menu. Change the wait
  (or turn it off) in Settings, Motion and sound, Screensaver.
- Opening a title from a card: the card's picture grows to fill the screen, its corners
  straightening and the wide artwork fading in, then the details page appears.

**Changed**
- Pictures fade in softly instead of popping in, and while they load a faint light sweeps across
  the card (all the cards in a row in step) instead of showing the title. The details page's
  "Loading details…" is a faint sweep too.
- Rows fade out gently at the right edge of the screen instead of being cut off.
- A very fine, still grain over the pages smooths out the visible steps TVs show in dark fades.
- Performance mode turns off the fades, the sweep, the soft edges, the grain and the growing card.

## 0.99.21

**Changed**
- Details page: your rating for a film or series is now one button on the first page, next to the
  sources button (⋯). It shows the rating you gave (or a faint thumbs up if you haven't). Press OK
  and it opens out into thumbs down, thumbs up and the heart; pick one and it closes again.
  Picking the one you'd already given clears it, and Back (or moving off it) closes it unchanged.
- The rating buttons are gone from the film's story page and the cast page, so there's just the
  one place to rate.
- Cast and crew page: smaller photos and logo tiles, tighter spacing, and the release date,
  runtime, age rating, country and awards in a line beside the first heading (a series' scores
  beside "Cast"), so the crew, the cast and the reviews all fit on one screen.
- Review cards are shorter (three lines of the review), with the quote mark tucked in the corner.

## 0.99.20

**Changed**
- Details page, cast and crew: Behind the camera and Cast now use the full width (about eight
  people across instead of five). Your rating (series) is a small set of buttons at the end of the
  first heading, and the release date, runtime, age rating, country, awards and scores sit in a
  line underneath, instead of a column taking up half the page.
- Network and studio logos are shown in their own colours on white tiles (on the details page and
  on the network's or studio's page), instead of all white.

**Fixed**
- The focus ring on a network or studio logo now follows the tile's corners exactly, and the tile
  no longer turns purple when you're on it.
- The ring on the first logo or photo in a row is no longer cut off on its left edge.

## 0.99.19

**Fixed**
- Back from someone's page (or the network's) really does land on their photo (or the logo) now:
  it keeps asking until the page is ready to take it.

## 0.99.18

**Fixed**
- Back from someone's page now lands on their photo in the cast or crew row, not on the first
  thing in the row.

## 0.99.17

**New**
- Choosing someone in the cast now opens their page instead of Search: their photo, what they're
  known for, when and where they were born, a short bio, and everything they've been in or made
  as posters, with what they did on each ("as Bruce Wayne", "Director · Writer") and ticks on what
  you've watched. All, Films or Series, and sort by Popular, Newest, Oldest, Top rated or A–Z.
  Chat shows and appearances as themselves are left out. OK on a poster opens it; Back returns to
  the poster, then to the cast member you chose.
- A Behind the camera row above Cast, in the same part of the page: the series' network or the
  film's studio as a logo button first, then the creators or directors, writers and composer with
  photos. Each opens its page the same way: a network's series or a studio's films and series,
  with the same sorting.

**Changed**
- Skip intro, Play now and Keep watching: the button you're on now has a thicker ring in your
  theme's colours, a light see-through fill and a soft glow (like the player's round buttons),
  instead of filling with the theme's colours.

## 0.99.16

**New**
- Skip intro and the Up next card at the credits match the player: see-through dark with an
  outline in your theme's colours, and whichever button you're on fills with the theme's colours
  and glows. The Skip intro ring empties in the theme's colours too.
- Up next: hold OK on a card for Remove from Up next. The show stays out until you watch another
  episode of it.
- Up next only shows episodes that aren't out yet when they're close: Settings, Home, Coming soon
  in Up next (Next 30 days, Next 6 months or Off; 30 days to start with). Dates further off show
  the year.
- Settings, Home, Hidden from Continue watching and Up next: everything taken off either row (by
  you, or by a Nuvio sync), to bring back.

**Fixed**
- The picture while you move along a film now floats on top of everything: no longer under the
  title, story, Skip intro or Up next, and the title and buttons no longer jump up to make room.
  Paused, the story steps aside while you move along instead of doubling up.
- A series opened from Continue watching or Up next now opens on that card's episode, and Play
  resumes or plays it. Opened from anywhere else, it picks the episode you're part-way through,
  else the one after the furthest you've finished, else Season 1 Episode 1, never the newest
  release (some add-ons list episodes newest first). The next episode at the credits and Mark as
  watched follow season order too.
- Shows no longer vanish from both Continue watching and Up next: a barely started episode (under
  30 seconds) no longer takes a show off both rows, and with Nuvio as the source for Continue
  watching, a sync only hides what Nuvio has really removed, not something it can't match, hasn't
  been sent yet, or that you watched in Axon since the last sync.
- Up next no longer shows an episode that isn't out yet (or has no date yet) as ready to watch.

## 0.99.15

**New**
- True black bars, on by default: while a film or episode fills the screen, nothing is painted
  around the picture, so with Dolby Vision and HDR the bars above and below are truly black instead
  of dark grey. Settings, Playback, Picture, True black bars turns it off if a thin bright line
  shows at the picture's edge.
- The time at the right end of the seek bar now counts down what's left (like −1:40:44).
- Dolby Vision, HDR10 and HLG badges have an outline in your theme's colours. Sound badges keep
  their white outline, and the 4K or 1080p badge stays filled.

**Fixed**
- The circle on the seek bar is no longer cut off at the very start or end of a film.

## 0.99.14

**Fixed**
- Leaving a Dolby Vision or HDR film (Sources, Back, a lighter version, or details from the end
  screen) now lets go of the video decoder completely and uses a fresh player for the next film.
  Before, a stopped player kept its decoder, which on some boxes left the TV in Dolby Vision or HDR
  output: a black screen or wrong colours until the box was restarted. Other films are stopped as
  before.

**New**
- Missed Skip intro (or Skip recap)? Pressing a button to bring the player up while you are still
  inside the intro offers it again: it comes back when the controls close or after a seek or pause,
  and it shows above the controls too (Up from the seek bar reaches it).

## 0.99.13

**Changed**
- The film player's title, badges and buttons are smaller, and the whole thing sits lower on the
  screen, closer to the bottom edge.

## 0.99.12

**Changed**
- A new look for the film and episode player. Everything sits at the bottom; the clock and when
  it ends stay top right. On the left, the title with badges for what's actually playing: the
  resolution (4K, 1080p) filled in your theme's colours, then Dolby Vision or HDR10, Dolby Atmos
  or DTS, and 5.1 or 7.1. After them, the year, length and genre (or the season, episode and its
  name). A long title puts the badges on a line under it.
- The seek bar runs the full width with the time so far on its left and the full length on its
  right, and the playhead always shows.
- One centred row of buttons under the bar: back 10, play/pause and forward 10, then Audio,
  Subtitles, Sources, Picture, Night mode, Stream info (and Next episode). The button you're on
  gets a ring in your theme's colours, and its name and setting appear just under it. Down from the
  bar goes straight to play/pause.
- The paused view and the quick bar while seeking use the same title line and seek bar.

## 0.99.11

**New**
- UFC and boxing in Sports. Follow them under Leagues, Fight sports, and Sports gets a Fights
  section: every upcoming UFC event and boxing fight, by day for the week ahead and then Later,
  plus the last week's results with how each one ended ("Benavidez stopped Cieślak in the third
  round").
- Each fight card shows the two fighters, the start time and, when the fight is in your TV guide,
  the channel it's on. OK plays that channel (or sets a reminder if it hasn't started). Fights are
  found in the guide by the fighters' names or the event ("UFC 335"), allowing for main cards that
  start in the early hours.
- While a fight night is on one of your channels, it takes the big panel at the top of Sports
  (unless one of your teams is playing).
- Every fight needs your own TheSportsDB key (Phone setup, Accounts, TheSportsDB). With the free
  key, Sports shows the next and last event only, and says so.
- A Fights row on Home, just below Your teams: fights on now and in the week ahead, in the same
  style as the match cards (deep red for UFC, deep gold for boxing). Hide or move it in Settings,
  Home layout.

**Changed**
- Your teams on Home uses smaller cards, the same size as your other landscape rows (and following
  the row's size setting). Each card is split diagonally in the two clubs' colours, taken from their
  crests, with each crest drawn big and faint in its corner, the score or kick-off time between the
  crests and the channel along the bottom.

## 0.99.10

**Fixed**
- On a film or series page, moving down into a row for the first time (More with…, People also
  watched, More like this, Cast, Reviews) now lands on the row's first card instead of the second.
  Rows you have already been in still return you to the card you left.

## 0.99.9

**New**
- Cinema has colour options: Settings, Appearance, Style shows a "Colour" setting when Cinema is the
  look. Gold (as before), Silver, Rose gold, Crimson, Emerald or Sapphire, for its highlights,
  outline, lines and headings.
- Cinema now uses the Billboard header on Home and the Billboard layout on film and series pages
  by default (you can still pick another under Home header and Details layout).

**Changed**
- Cinema is a little smaller: its buttons, the sidebar's icons and text, the Play and action buttons
  on film pages and the capital headings in rows and Settings.
- Each look shows only its own options in Settings, Appearance: the colour themes (Theme) only in
  Axon, Colour only in Cinema, and Gradient and Page brightness only in Adaptive art. Page brightness
  now applies in Adaptive art only.

## 0.99.8

**Fixed**
- Adaptive art's film and series page: the cast names no longer run into the buttons at the
  bottom left. With the poster on the right they now sit on a line of their own above the buttons,
  together with when it ends.

## 0.99.7

**New**
- The player's seek bar shows how much is buffered ahead of where you are, as a lighter shade
  between the track and the progress.

**Fixed**
- Pressing Back while a trailer autoplays on a film or series page now stops the trailer and
  shows the page again, instead of leaving it and going back to Home. A second Back leaves as usual.

## 0.99.6

**New**
- Page brightness: Settings, Appearance, Style has a new setting from 100% down to 40% in steps of
  10. It dims the glows, the colour behind pages, the artwork (but not a full-screen trailer) and
  Music's colour on every screen in every look. 100% is exactly as before.
- Adaptive art has a Gradient setting: Aurora (the title's colour and its neighbours on the colour
  wheel, new and the default), Fade down (its colour fading smoothly to black) and Soft wash (the
  previous one). Very bright titles, white or yellow artwork, are now toned down in Adaptive art so
  the page doesn't glare.
- Adaptive art's sidebar has a coloured edge line: a thin line down the open panel in the title's
  colour, glowing brightest beside the page you're on.

## 0.99.5

**New**
- Each Look now has its own background light: Cinema a warm gold beam from the top centre, Bold
  streaming flat black with a red glow rising from the floor, and Adaptive art a big wash of the
  colours of the title you're on. Axon keeps its two corner glows.
- Each Look has its own sidebar: Cinema sharp, with a gold marker, spaced capitals and a fine gold
  edge; Bold streaming a solid panel, a thick red marker and heavier type; Adaptive art a panel and
  marker in the colour of the title you're on.
- Film and series pages have their own layouts too: a centred cinema screen (Cinema), a billboard
  with a bigger title (Bold streaming) and a poster stage with a large poster (Adaptive art).
  Settings, Appearance, Style has a "Details layout" setting next to "Home header" to mix them.
- The Looks reach the rest of the app: buttons, rows and panels take each Look's corners (sharp for
  Cinema, tight for Bold streaming, softer for Adaptive art), Cinema's buttons and headings are in
  spaced capitals and Bold streaming's in heavy type, progress lines and the player's seek bar are
  fine in Cinema and heavy in Bold streaming, and Settings headings follow the Look.
- Axon looks exactly as before.

## 0.99.4

**New**
- Looks: Settings, Appearance, Style now has a Look setting. Axon is today's style, exactly as
  you have it set. Cinema (true black, gold, film-poster lettering), Bold streaming (pure black,
  big bold type, one red accent) and Adaptive art (the page glows in the colours of the title
  you're on) bring their own colours, lettering, cards and focus outline to every page. Switching
  back to Axon puts all your own settings back.
- New Home headers: Letterbox (a cinema screen in the middle with the title under it), Billboard
  (artwork and trailer right across the top, a big title on the left), Poster stage (a large poster
  beside the details) and Minimal (just the title and facts, with the rows sitting higher).
  Each Look has its own; "Home header" in the same place lets you mix, for example Cinema with
  the Billboard header. Classic is today's header and stays the default for Axon.
- Trailers always play as a whole picture, never cropped or enlarged, in every header.

## 0.99.3

**Changed**
- Rate films and series is now a random mix, a fresh one each time you open it: things in your
  library, things you've started or watched (even if you never marked them watched), titles like
  the ones you've liked, and what's popular now, films and series together.
- "Show more" at the bottom brings another batch of 30 and puts you on its first poster. Titles
  you've rated never come back in a later batch, and nothing shows twice in a visit.
- Hold OK on a poster you haven't seen: it's hidden from Rate films and series for good (this
  isn't a rating, so it doesn't change your taste). Focus moves on to the next poster.
- Kids profiles only get age-suitable suggestions from the popular and "like your likes" part of
  the mix.
- Without a TMDB key you get your library and what you've watched; with one, the rest of the mix
  comes in too.

## 0.99.2

**Changed**
- Trailers no longer zoom in to hide black bars that are part of the video, so the picture is
  never enlarged. Trailers still fill their space the way artwork does.

## 0.99.1

**Changed**
- Settings with several choices now open a list under the setting instead of changing one step
  at a time each time you press OK. The current choice is ticked; pick another with OK, or press
  Back to leave it as it is. This covers every choice in Settings, including languages, trailer
  waits, sizes and styles, as well as a profile's age limit.

## 0.99.0

**Changed**
- Instant trailers work differently. Once you rest on a title, the first seconds of its trailer
  are saved to the box's storage, and the trailer starts from there when the wait is over. Before,
  Axon kept a hidden player ready, and that held onto one of the box's video decoders, which made
  trailers choppy. The saved starts are kept after Axon closes; the oldest are cleared first.
- Details pages have their own trailer wait: Settings, Motion and sound, "Start after, on details
  pages". A trailer no longer carries straight on from Home.
- Home: the logo and synopsis stay where they are while a trailer plays.
- Axon asks YouTube for far fewer trailers: only once you've rested on a title for over a second,
  and in one way rather than two. The iPhone way no longer gave anything playable.
- When YouTube asks to "confirm you're not a bot", Axon leaves YouTube alone for ten minutes and
  uses IMDb's trailers in the meantime.

## 0.98.2

**Changed**
- Home: the trailer no longer grows across the screen. It stays where the picture is, top right.
- Home: the picture and trailer are shorter, so the posters cover only a thin faded strip at the
  bottom instead of a large part of it.
- Home: the header is shorter, so the first row sits higher.
- Test trailers now opens all the results in a panel instead of the cut-off help line. The 4K
  line says what was asked for, what YouTube offered and which size and format Axon chose.

## 0.98.1

**Changed**
- Trailers start sooner when YouTube won't play them. Axon now checks that YouTube will let a
  trailer download before handing it to the player. If it won't, Axon moves on straight away
  instead of the player failing first.
- New backup for trailers: IMDb's trailer for the title, played in Axon's own player (usually
  1080p). It's tried before YouTube's web player, which is now the last resort.
- Settings, Tools, Test trailers now also tries a 4K trailer and the IMDb backup. For 4K it shows
  which way YouTube answered, the biggest size offered, what this box can play, and whether the
  download was allowed.

## 0.98.0

**New**
- Instant trailers: once you settle on a title, its trailer loads quietly in the background
  during the usual wait, so it starts the moment the wait is over. Open the details page while
  a trailer is playing and the same trailer carries on from where it was, almost at once.
- A version that keeps stopping to load (three times within ten minutes) now offers "Switch to a
  lighter version". It looks for a clearly smaller or lower-quality version from the same add-on
  first and carries on from where you were. If there isn't one, the sources list opens with a note.

**Fixed**
- A trailer could be heard behind a film while it was buffering. Every trailer and theme tune is
  now silenced the moment a film or channel opens, and none can start while one is open.
- Films stopping to buffer partway through with big 4K files: the player now keeps up to two
  minutes ready ahead, using up to half the memory the app can use, instead of only the
  10–15 seconds the usual memory limit allowed.

## 0.97.0

**Changed**
- Up next, reworked:
  - It now looks exactly like Continue watching (same cards, size and spacing), with each show's
    next episode and "Up next", "New" or the date where the time left would be.
  - Shows you've watched in the last 14 days, with the episode after the furthest one you've
    finished. An episode counts as finished when it's marked watched or you got to 90%.
  - A show you're part-way through an episode of stays in Continue watching, and moves here with
    the next episode once you finish it.
  - Shows you're caught up on that have more coming in the next six months, with the date.
  - At most 15, most recently watched first.
- Trailers on details pages now fill the whole screen, edge to edge, with no blur or soft edges,
  and a shade in your theme's colour behind the logo and along the bottom. Any press brings the
  page back.

## 0.96.0

**New**
- Settings → Playback → Episodes and endings → "Next episode without known credits": when Next
  episode appears on episodes whose credits aren't marked: when it ends, at 97, 98 or 99% (99% to
  start with), or one to three minutes before the end. It used to appear only once the episode
  had finished.

**Changed**
- The Next episode countdown holds while you're paused (or the picture is buffering), and carries
  on when it plays again.
- The Skip intro and Skip recap button goes away after 10 seconds if you don't use it.

## 0.95.0

**Changed**
- Up next now shows the next episode you haven't watched of every series you're watching (the one
  after the furthest you've finished), not just the newest episode out. Episodes out in the last
  10 days say New.
- Up next also shows shows you watch with episodes coming in the next six months, with the date.
- Up next sits just below Continue watching, always, with the same card size.
- "Because you watched" is now based on something you really watched (a film you finished, or a
  series you've watched two or more episodes of), a different one of your last five each day. It
  shows what people who watched it also watched (series for a series, films for a film), in order
  of your taste, leaving out what you've seen, are part-way through or rated down. Without a TMDB
  key, it shows titles sharing at least two genres, not just one.

## 0.94.2

**Fixed**
- Subtitles from add-ons like OpenSubtitles now show up. Axon only waited a moment and a half for
  them when a film started, and OpenSubtitles often takes several seconds, so they were left out
  and never added. Now Axon waits a little longer, gives slow add-ons up to 20 seconds, adds
  subtitles that arrive after the film has started (it pauses for a second to take them in, from
  the same place), and asks again next time if an add-on had nothing.
- In the player's Subtitles, Audio, Timing and look, and Details panels, pressing down at the
  bottom of the list (or past any edge) no longer jumps to the player controls.

## 0.94.1

**Changed**
- Top 10 numbers: about 70% of each number now shows beside its poster, so narrow ones like 1 and
  4 aren't hidden behind it.

**New**
- Settings → Home → Poster spacing: Tight, Normal, Roomy or Wide, for every row.
- Settings → Home → Size of every row: sets Small, Medium or Large for all your rows at once.
  You can still change a single row afterwards.

## 0.94.0

**Changed**
- Top 10 numbers are bolder, line up with the top and bottom of the poster, and sit partly
  behind it, as on the big streaming services.
- Top 10 rows carry on past 10 when the catalogue has more (11, 12 and on, in both looks).
- Any catalogue row on Home with more than 25 titles ends with a See all card, which opens the
  whole catalogue as a grid that keeps loading as you go down.

## 0.93.0

**Changed**
- Catch-up is much easier to spot:
  - Channels with catch-up have a bright "↺ 7d" tag in the channel list, the guide and the
    player's channel list (it was a faint outline before).
  - In the guide, past programmes you can watch again are tinted and start with "↺", and the top
    of the guide says "Catch-up: watch anything from the last 7 days" on those channels.
  - Settings → Playlists shows, for each playlist, how many of its channels have catch-up (or
    that the playlist doesn't mark any).

## 0.92.1

**Changed**
- The TV guide is back to how it was before 0.92.0 (the picture top left, channel names, times in
  each programme).
- Top 10 rows' numbers have a new look: heavy and wide, nearly as tall as the poster, filled with
  the page colour and outlined, standing on the poster's bottom edge with the poster overlapping
  them, as the big streaming services show their Top 10s.

## 0.92.0

**Changed**
- A new look for the TV guide, in the style of the UK's own TV guides:
  - What you're on is large across the top: the title, "3:00 PM to 3:45 PM", Live and minutes
    left, "Replay available" on catch-up, and what it's about.
  - Its picture fills the top right and fades into the page. Resting on a channel plays it live
    there (with Channel previews on), as before, and OK still watches it full screen.
  - Channels show their number and a big logo (the name only when there's no logo).
  - Programmes are a single line: just the title, with a play mark on what you can watch now or
    replay. No more times in every block.
  - A "Today 8 Dec" chip over the channels, and a thin line for now.

## 0.91.0

**Changed**
- Settings is tidier: every group in every section now folds away and starts folded, so each
  section opens as a short list. A folded group shows what it's set to ("Plays automatically,
  retries on"), and Axon remembers which ones you opened while it's running.
- Smoother all round: groups slide open and closed, the page scrolls gently to show the one you
  opened, changing section eases the new page in, and changed values slide into place.
- Playback has a new "Choosing sources" group (quality limit, instant sources, best quality first,
  trusted release groups and the like), and the format check now sits next to Picture. In System,
  Phone and Checks are one "Tools" group.

## 0.90.0

**New**
- Top 10 rows: what's most watched on Netflix, Prime Video, Disney+, Apple TV+, NOW and 70 more
  services, in the UK or any of 118 other countries (or worldwide), as rows on Home in Axon's own
  Top 10 look. Add them in Settings → Home → Top 10 rows, or from your phone on the setup page's
  new Top 10 tab: choose a country, a service, and films, series or both.
- They're normal Home rows: move, rename, resize or hide them like any other. On the phone you can
  move them up and down and remove them too.
- Charts come from FlixPatrol's daily Top 10s (as copied by the fp-crawler project), or JustWatch
  when that has nothing, the way Ranked Poster finds them. Each title is matched to the real film
  or series (with your TMDB key, or Cinemeta), so it opens like any other; anything that can't be
  matched for sure is left out. Rows refresh every few hours, and keep the last chart for up to a
  week if the sources are down.

## 0.89.0

**New**
- Picks, a new place in the side menu: Axon's own film and series curator. It learns on this TV
  from what each profile really does: what you finish, binge, stop early and rate. Nothing leaves
  the TV for this, and it needs no account (just your TMDB key, for what titles are made of).
  - Every pick says why it's there: "Because you love Denis Villeneuve's films", "With Emily
    Blunt, from Sicario", "Because you binged Severance".
  - Choose a mood (feel-good, edge of your seat, mind-bending, funny, scary, family night and
    more), how long you've got (under 90 minutes, up to 2 hours, a series) and when from.
  - Watching with someone? Pick their profiles too, and the picks have to suit everyone.
  - Hold OK on a pick to love it, like it or say not for me, and your picks follow.
  - The line at the top says what it has learned: "You love sci-fi and thrillers, especially
    Denis Villeneuve."
- Ask for anything, in your own words: "films like Inception, but without the dreaming". Uses
  your own key with Claude, OpenAI, Gemini, Groq or any OpenAI-style service (add it on the phone
  page, under Accounts, AI). You can see exactly what gets sent before it goes, and every answer is
  checked on TMDB, so only real titles show.
- Home's For you row now comes from Picks, with the reason over the picture as you move along,
  and up to three new rows for your separate tastes ("More sci-fi thrillers for you", "More
  romcoms for you") rather than one blend of everything.
- Prefer trusted release groups: within the same quality, releases from groups known for good
  encodes come first, and known low-quality groups go last. Sources show "Top release", "Trusted
  release" or "Low quality release". Group lists from TRaSH Guides (MIT licence).
- Format check (Settings → Playback): tests which picture and sound formats this box and your TV
  really play (HEVC, HDR10+, Dolby Vision profiles, AV1, VP9, VC-1, XviD, Dolby and DTS surround),
  by opening the box's own decoders with each one. It suggests settings (quality limit, HDR, frame
  rate matching) to change in one press, and sources in a format the box can't play go to the
  bottom, so auto-play and retries never start with them. A quick version runs by itself.

## 0.88.0

**New**
- Automatic retries. When a version won't start, gets stuck loading, can't be got ready by your
  debrid service, or stops working part way, Axon moves on to the next best version by itself,
  from the same place, and shows "Trying another version · Attempt 2 of 5" while it does. After
  5 tries it stops and shows the list, with the ones that didn't play marked, so you can choose.
- On by default: Settings → Playback → "Try another version if one fails".

## 0.87.0

**New**
- Backup and restore (Settings → Backup). One file holds everything you've set up: profiles and
  their PINs, playlists, add-ons, settings, sign-ins and keys, Continue watching, watched and your
  library. It's locked with a passphrase you choose, so the sign-ins inside are safe even if
  someone gets the file. Backups are kept on the TV (the last few) and in Downloads/Axon.
- Restore puts a backup back. A copy of how things were is saved first, so you can undo it, and
  Axon restarts and downloads your channel lists again.
- The phone page has a Backup tab: download a backup straight to your phone, or send one from your
  phone to the TV. The easy way to move everything to a new TV.

## 0.86.1

**Fixed**
- Backing out of a film or episode while it's still starting (getting the link from your debrid
  service, or the TV switching frame rate) now stops it properly. Before, it carried on in the
  background, the "Getting it from…" screen ignored Back until the service answered (a dark screen
  you couldn't leave), and a start that went wrong half way could stop every film after it from
  playing until the app was restarted.

## 0.86.0

**Changed**
- Live TV: the preview no longer changes channel as you scroll. OK on a channel plays it in the
  preview, and it keeps playing while you look through the list (with "Playing: …" on the picture
  when you're on another channel). OK on the channel that's playing opens it full screen.

## 0.85.0

**Catch-up, done properly**
- You can see which channels have catch-up: a small "↺ 7d" mark (how many days back) beside them in
  the channel list, the guide and the player, and a new Catch-up group in the categories with just
  those channels.
- Rewinding live TV further back than you've watched now carries on with the channel's catch-up
  (back to the start of the programme and beyond). On a channel without catch-up, Axon says so,
  so you know why it stops.
- Start over: the programme on now can be watched from its start (the button in the player), then
  catches up to live.
- Replays can be skipped through properly: the bar covers the whole programme, and moving re-asks
  the provider for the stream from that point (as TiviMate does), instead of a stream that can't be
  moved through.
- Replays start a couple of minutes early and run a few minutes late, as guides are often out
  (Settings, Live TV: Catch-up start early / run late).
- When a replay finishes, the next programme on the channel follows on, until it catches up with
  live TV.
- Xtream: replay times are sent in the provider's own time zone (wrong times were the usual reason
  for replays playing the wrong part or failing), and the provider's second replay link form is
  tried if the first won't play.
- M3U playlists: catch-up set once for the whole playlist, the "xc" catch-up type, Kodi-style time
  placeholders and Flussonic's other link forms are understood.

## 0.84.0

**Faster**
- Home and Discover: moving from one poster to the next only redraws those two posters, not every
  row on the page (before, each press rebuilt the whole page).
- Scrolling rows and pages, opening the sidebar and changing pages are quicker and crisper: shorter
  movement with no long slow finish.
- The header waits a moment longer before changing to the title you're on, so tapping along a row
  doesn't keep loading backdrops and colours for every poster you pass.
- The glow around the poster you're on is drawn once and reused, instead of being blurred again on
  every frame.

**New**
- Speed meter (Settings, Appearance, Motion and sound): a small readout in the corner showing how
  many frames the TV drew in the last second of movement, how many were slow, and the slowest one.

## 0.83.0

**Faster**
- The player is on the newest Media3 (1.11), the same version Haven uses.
- Sound the TV can't play itself (DTS, Dolby TrueHD and the like) is handled by Axon's own build
  of Media3's FFmpeg audio decoder, made for this exact player version from the official source,
  instead of a third-party copy that lagged behind.

## 0.82.0

**Faster**
- The player is updated (Media3 1.9). Holding Left or Right in a film or episode now scrubs: the
  picture shows each new spot straight away instead of loading properly at every step.
- Pictures load faster and use less memory (a newer image loader), and fade in quicker, so rows
  don't feel slow while you scroll. Full-screen artwork while a film starts is a sensible size
  instead of TMDB's originals (often 4K).

**New**
- Performance mode (Settings, Appearance, Motion and sound): for slower TV boxes. Turns off
  everything that keeps moving or glowing: the focus glow, colour from artwork, blurred backdrops,
  moving artwork, seasonal snow, Music's colour wash and picture fades.

## 0.81.0

**Faster**
- Axon is now built on the latest Android tools and screen framework (it was two years behind).
  Scrolling, focus and lists are smoother across the app, especially on lower-powered boxes.
- Axon's own screens are now compiled ahead of time on the TV, not just the libraries it uses, so
  pages and scrolling run at full speed from the first launch instead of warming up over a few days.
  (Android does this in the background while the TV is idle, so give it a little while after updating.)

## 0.80.0

**New**
- Music search uses Axon's own keyboard, like the main Search, with suggestions as you type
  (artists, songs and albums that match) and your recent music searches before you type.
- With the lyrics open in Now Playing, the progress bar and play buttons step aside so the lyrics get
  the room. Down from the icons brings them back; they go again when you move up off them.

**Fixed**
- Music Home: moving down always lands on the first cover of each row, and rows no longer slide
  along by themselves. The page also stops at the same height for every row, so scrolling up and down
  is smooth again. Going down from the tabs to Play on your mix doesn't move the page.
- Artist pages: down from the last song lands on the first album, and the names under similar artists
  are no longer cut off. Opening a similar artist starts at the top of their page, and coming back up
  to the top shows the whole header. Down at the very end goes back to Play at the top.
- Choosing an artist's name in Now Playing opens their page straight away (no Back needed).
- Choosing the Search tab no longer loses your place.
- Sports: goalscorers now show on results (ESPN only answers one day at a time).

## 0.79.0

**New**
- Sports: live and finished football matches show who scored and when ("Saka 23′, 67′"),
  with penalties and own goals marked. Shown on the match cards (Sports and Home) and in full on
  the big match at the top. The goals come from ESPN (no account needed), and update with the live
  scores. A match ESPN doesn't have just shows the score as before.

## 0.78.0

**New**
- Now Playing has a Stop button: the music stops and Now Playing leaves the sidebar.

**Fixed**
- Opening an artist from Now Playing (OK on their name) no longer crashes the app. An artist,
  album or search page listing the same album or artist twice could crash it.
- Now Playing in the sidebar no longer has a dot on it that looked like a notification.
- Music Home: going down from the tabs to Play on your mix no longer moves the page.
- Moving down into a row of covers on Music pages always lands on its first cover (scrolling the row
  back to the start if needed), instead of one somewhere along it.

## 0.77.0

**New**
- Hold OK on Play on a details page for more ways to play: the same source as last time, choose a
  source yourself, play from the beginning, or play with subtitles on or off this time only. The
  menu can also mark it watched, play the trailer, add it to or remove it from My List, and take it
  out of Continue watching.
- Hold OK on an episode for the same ways to play it (same source, choose a source, from the
  beginning, subtitles), as well as the watched options it already had.
- Back from a title you opened from More like this or People also watched goes back to the title
  you came from.

**Fixed**
- Moving down into More with…, People also watched and More like this lands on the row you can
  see, and each row scrolls into view as you move to it, instead of a hidden row under the header.
- Opening a title from those rows gives it a fresh page with Play chosen, instead of a page that
  wouldn't scroll and where OK opened a different film.

## 0.76.0

**New**
- Music has three tabs: Home, Search and Library.
- Music Home: a big banner for your mix (or the UK's number one), Jump back in (albums and
  playlists you opened lately), and "Made for you": Your Mix, Discover, and a mix for each artist
  you play most, all made by Axon from your listening. Bigger covers and headings, and the page
  takes on the colours of the cover you're on.
- Library: Liked songs, playlists you make (New playlist), saved albums and playlists, artists you
  follow, and your YouTube playlists when signed in. Save an album or playlist and follow an
  artist from its page; hold OK on a song to like it or add it to a playlist.
- Playing a song (from search or a Home row) carries on with similar songs.
- Now Playing: a heart to like the song, and a Queue: see what's next, OK to jump to a song, hold
  OK to play it next or remove it.
- Now Playing is in the sidebar while music plays (its cover and title): one press away from any
  page, no Play/Pause button needed.

**Changed**
- The bar at the bottom no longer pops up; Now Playing is in the sidebar instead.
- Liked on YouTube shows only music (YouTube's Music category), not every video you've liked.

**Fixed**
- Focus jumping to the sidebar in Music: starting a song no longer redraws the page under you,
  Home rows no longer vanish and come back while you're on them, and the hidden bar at the bottom
  no longer catches the remote when you scroll down. If focus is ever lost on an album or artist
  page, it comes back to the page's Play button.
- Moving into a row of covers lands on the first one in view (or the one you were on), not a
  random one.
- Artist pages: the banner fades out at every edge, and the artist's photo is no longer cut off
  at the top.

## 0.75.0

**New**
- YouTube Music, built into Music: search songs, albums, artists and playlists, open album,
  artist and playlist pages, and play, without signing in or adding anything. It also joins the
  race for songs from the charts and your other add-ons. Switch it off in Settings, Add-ons.
- Sign in to YouTube (optional): your YouTube playlists and liked songs appear on Music's Home.
  It uses Google's TV sign-in (a code at google.com/device) with a free Google app of your own,
  set up from your phone (Accounts, YouTube). Axon never sees your password; the sign-in is
  stored encrypted.

## 0.74.1

**Changed**
- Music: a clearer message when an add-on refuses a search or a song — "refused access; may need
  an Eclipse account or have other restrictions" — instead of a bare code. The add-on test in
  Settings says the same.

## 0.74.0

**New**
- Music asks every installed music add-on for each song at the same time, and plays whichever
  comes back first with something playable (encrypted streams it can't unlock don't count).
- A new mini player: a small floating card at the bottom with the cover, song, artist and quality,
  play/pause and next. It slides away while you move around and comes back when you stop. It
  shows on every page while music plays; on the Music page Down reaches it and OK opens Now
  Playing.
- Play/Pause on the remote opens Now Playing from anywhere while music plays (and plays or
  pauses once it's open).
- Now Playing: OK on the artist's name opens their page; a Radio button starts a radio from the
  song (it carries on, and what follows becomes the radio); an ⓘ button shows where the song is
  playing from, its quality and format, and which add-ons couldn't play it. Lyrics has its own
  button there too.
- Long-press menus in Music have proper icons (play next, add to queue, radio, artist, album).

**Changed**
- The add-on's name is no longer shown under the song; the quality badges stay.

**Fixed**
- Music rows: cards no longer zoom on focus, and the row and page glide to a fixed spot, without
  the bounce.

## 0.73.3

**Changed**
- Music add-on links without /manifest.json on the end now install (it's added for you).

## 0.73.2

**New**
- Music: when a song plays from the backup add-on, the bar and Now Playing say why the first
  choice wasn't used, e.g. "Nebula (Cloud: encrypted)" or "(Cloud: doesn't have it)".
- Settings, Add-ons: "Test" for each music add-on. It tries a well-known song and shows what came
  back (answer codes and field names only, never links or tokens), to find out why one isn't used.

## 0.73.1

**New**
- Music search has four tabs: Songs, Artists, Albums and Playlists (with how many of each).
- Start radio: hold OK on a song or an artist. A radio mixes their best-known songs with songs by
  artists like them, and keeps going.
- OK on the song that's already playing opens Now Playing.
- Music videos: when the add-on sends one with a song, it plays silently behind Now Playing, in
  time with the music (darkened so the words stay clear). The cover itself stays still.

**Fixed**
- Music rows: the left edge of the first cover is no longer cut off, and moving left and right
  glides without the little bounce.

## 0.73.0

**New**
- Music Home: Recently played, Top songs and Top albums in the UK, a Worldwide chart, New
  releases, and "More like" and "Artists like" the artist you played last. Songs and albums from
  the charts are found in your music add-ons when you play or open them.
- Lyrics on Now Playing: the speech-bubble button shows lyrics that keep time with the song, the
  line being sung bright (from LRCLIB). Songs without timed lyrics show the words as they are.
- Hold OK on a song: Play next, Add to queue, Go to the artist, Go to the album.
- When the queue runs out, Music carries on with songs like the last one.
- Artist pages: photo, banner and story (TheAudioDB) when the add-on has none, and artists like
  them.

## 0.72.0

**New**
- Music, Now Playing: OK on the song in the music bar opens it full screen. The cover sits large
  on the left and settles back a little when paused; the song, artist and album, the quality, a
  seek bar (Left and Right move 10 seconds), and big previous, play/pause and next on the right,
  with the next three songs underneath. Behind it, the cover's own colours drift slowly.

## 0.71.0

**New**
- Music: add-ons that play songs found by your other music add-ons (like Eclipse's Cloud, which
  can't search) can now be added. Songs you find (with Nebula, say) play through them first, in
  their quality, with the song's own add-on as the backup if they don't have it or it won't play.
- The bar shows where a song is playing from and its quality ("Cloud · FLAC 24-bit / 96 kHz").
- The next two songs are got ready while one plays, so the next starts straight away; links are
  remembered while they last, and a song an add-on is still preparing is checked on sooner.

## 0.70.2

**Fixed**
- A crash when pressing a direction button just as you came back from a film or episode (or as
  a row scrolled away): focus could be sent to something no longer on screen. Every place that
  sends focus somewhere now checks it's there first.

## 0.70.1

**New**
- Settings, Add-ons: your music add-ons are listed at the top, and can be removed (OK twice).

## 0.70.0

**New**
- Music (first version): a new page in the sidebar. Add a music add-on from your phone (Phone
  setup, Add-on, Music add-on; the Eclipse Music add-on format), then search songs, albums,
  artists and playlists, open album, artist and playlist pages, and play. A bar along the bottom
  shows what's playing with previous, play/pause, next and stop. Songs an add-on is still getting
  ready show its message and start when ready. Add-on links are stored encrypted.
- Music keeps playing while you move around the app; films, episodes and live TV pause it, and
  trailers don't start over it. Not shown on kids profiles.

## 0.69.0

**New**
- Warm up the video: when a film or the next episode has its link ready on the details page, the
  first few seconds of the video are loaded too, so Play shows the picture straight away. On with
  "Prepare in the background" (Settings, Playback); it uses about 24 MB each time it runs.
- Sources that an add-on leaves for the app to resolve with your own debrid account (AIOStreams,
  Comet and others in that mode) now play. Your debrid key never goes to the add-on.
- Debrid, Try first: with more than one service connected, choose which one a torrent source goes
  to first (Settings, Accounts, Debrid).

**Changed**
- TorBox only adds sources it already has. A source that isn't ready says so at once, instead of
  after a wait, and nothing half-downloaded is left in your TorBox account.
- Trackers from the add-on are passed on with each torrent, so services find it quicker.
- The same source asked for twice at once (prepared on the details page, then Play pressed) makes
  one request to your debrid service, not two.

## 0.68.2

**Fixed**
- Series details: moving down to the seasons lands on the season you're on, and into the
  episodes on the episode you're up to (the row already moved along to it), instead of the first
  season and episode 1.

## 0.68.1

**Fixed**
- Sports: when leagues you follow show no matches, the page now says why (no football-data.org
  token yet, the token turned down, too many requests, no connection, or simply no matches this
  week) instead of staying blank. A failed fetch is retried within a minute.

## 0.68.0

**New**
- Home, Add a list: search public lists on MDBList and Trakt, and your add-ons' catalogues, and add
  them to Home as rows. Filter by All, or pick MDBList, Trakt or Add-ons. Trakt needs a free
  Trakt Client ID, added from your phone (Accounts, Trakt). Delete a list from its menu in Home
  settings.
- Home settings: each row has ↑, ↓ and Hide buttons. Focus stays on the button, so pressing ↑
  three times moves the row up three places. Hold a row (or ↑/↓) to move it straight to the top
  or bottom.
- Move to top and Move to bottom wherever things can be reordered: Home rows, live categories,
  channels (your own order), add-ons and collection shelves. Hold the Up/Down buttons, or find it
  in the item's menu.
- Lists go round: Up at the top goes to the bottom, and Down at the bottom back to the top. In
  Settings (sections and options), the sidebar, Add a list and long-press menus. Holding the key
  stops at the end. Where something sits above a list (like the Live TV tabs), Up still goes to it.

## 0.67.0

**New**
- Sports has a new look. A big panel at the top shows the match that matters most right now: one
  of your teams live, or their next game, with large crests, the score or kick-off time, and the
  channel it's on.
- Match cards show both crests either side of the score (or kick-off time), tinted with the two
  clubs' colours, with the channel from your TV guide along the bottom. After full time the
  losing side is dimmed.
- Live matches have a pulsing red dot, and HT at half-time.
- League tables for the leagues your teams play in, with your team highlighted. OK opens the
  whole table.

**Fixed**
- Picking a page from the sidebar (Live TV especially) closes the sidebar straight away instead
  of lingering while the page loads.
- Settings: Left from an option lower down a long list goes back to the section list, not out to
  the sidebar.
- Who's watching: when it's shown at start-up, the profiles take focus again (Home behind it was
  taking it), and trailers no longer start playing behind it.

## 0.66.0

**New**
- Sports: follow whole football leagues, with live scores. Choose them under Sports, Leagues:
  Premier League, Championship, Champions League, La Liga, Bundesliga, Serie A, Ligue 1,
  Eredivisie, Primeira Liga, Brasileirão, and the Euros and World Cup when they're on. Uses a
  free football-data.org token, added from your phone (Accounts, Football).
- Sports is now laid out by day: Live now, Today, Tomorrow, the rest of the week, then Results.
  Scores refresh every minute while a match is on.
- OK on a match that's on plays the channel showing it in your TV guide. OK on a match later on
  sets a reminder for it instead.

## 0.65.0

**Changed**
- Home: New episodes is now Up next, one row for everything waiting for you. It holds the next
  episode after one you finished, episodes out in the last 10 days you haven't started, and
  episodes airing in the next two weeks ("Tomorrow", "In 5 days"). Each card's badge sits on
  its own in the top corner. Once you start an episode it moves to Continue watching, which is
  now only what you're partway through.
- Live TV, Channels: back to the earlier layout (categories on the left that slide away, preview
  on the right).

**Fixed**
- Home: hiding a row moves focus to the row below it, not off to the sidebar. The same goes for
  removing a card from Continue watching or marking it watched: focus moves to the card beside it.
- Cards across Home and Discover no longer rebuild themselves at the moment they take focus,
  which could drop the remote off the page.

## 0.64.0

**Changed**
- Live TV, Channels: laid out like TiviMate and the new guide. The picture is top left and plays
  the channel you're on. Beside it is what's on: time, progress, minutes left, the description
  and what's next. The full-width channel list sits below. Left (or Back) slides the categories in
  over the list; OK or Right on one opens it.
- The pink dot on Library in the sidebar is gone.

**Faster**
- Player: while a film or channel fills the screen, nothing behind it is drawn any more. The pages
  underneath were being redrawn under the picture with every change, which was slowing down the
  buttons.
- Choosing a source: the list is worked out once instead of on every move, and rows keep the same
  height when you move onto them. Each source's details are read once, and the page behind isn't
  drawn.

## 0.63.0

**New**
- Settings, Playback, HDR: Auto, Prefer SDR, SDR only or No Dolby Vision. Auto hides Dolby
  Vision releases your TV can't show (they play with odd colours) and lists HDR last if your TV
  has no HDR. Prefer SDR lists normal versions first. If the setting would hide every source, it
  steps aside rather than leave the list empty. Auto-play follows it too.
- Sound in more films: an FFmpeg audio decoder (the same kind Haven uses) plays DTS, TrueHD and
  other audio your TV or soundbar can't handle itself. Anything the TV can play still goes
  straight to it.

## 0.62.0

**Changed**
- TV guide laid out like TiviMate, in Axon's own style. The picture is top left and plays the
  channel you're on (with Channel previews on). Beside it are the programme, its time, how far
  in it is, the minutes left and what it's about. The whole grid sits below, with numbered
  channels and more rows on screen. The list's name is top right, and Left still slides the
  categories in.

## 0.61.2

**Fixed**
- TV guide: Right moves along the programmes again. The programme you landed on was rebuilt the
  moment it got focus, so the remote fell out of the guide onto the sidebar and back, over and over.
- Player: 4K films in widescreen showed "1080p". The picture size is now judged by its width.

**Changed**
- Player controls are plain icons. The one you're on gets a white circle behind it, with no
  line underneath and nothing animating, so moving between them stays quick while a film plays.

## 0.61.1

**Fixed**
- Settings: Right (or OK) on a section, such as Live TV, goes into its settings again. It could
  bounce straight back to the list, so it looked like nothing happened.
- Live TV: Right on a category always opens it, the same as OK. A big category waits until its
  channels are there instead of doing nothing, and an empty one says so.
- Leaving a page no longer pulls focus back to it on the way out, which could leave the new page
  with nothing selected.

## 0.61.0

**New**
- Live TV, Channels: open a category (OK or Right) and the category list slides away. The channel
  list moves left and gets wider: each channel shows what's on with how far in it is and the
  minutes left, and what's next with its start time. Back, or Left, brings the categories back on
  the one you're in.
- Hide categories: hold OK on a category and choose Hide. Hidden categories are left out of the
  list, All channels, the TV guide, search and channel up/down. They wait under Hidden categories
  at the bottom of the list.
- Move categories: hold OK on one, choose Move up or down, then Up and Down to move it and OK to
  put it down.
- Hold OK on a channel for a menu: favourite it, hide it, or move it in your own order.
- Settings, Live TV: Sort channels (by number, by name or your own order); Categories (every
  category, to show, hide and reorder, kept per playlist); Hidden channels (to show them again);
  Start on the last channel (opening Axon plays it full screen).
- TV guide: Left from the channel column opens the categories over the guide; pick one and it
  closes.
- TV guide reminders: OK on a programme that hasn't started sets a reminder (a bell shows on it).
  When it starts, a pop-up offers to switch to it, even from a film.

**Changed**
- App updates: checked 20 seconds after Axon opens, then every 4 hours while it's open. The "new
  version" message waits until nothing is playing and stays up for about 8 seconds. The dot on
  Settings stays until you install it.

**Fixed**
- TV guide: rows are kept in place by position, so a list that changes while you scroll can't
  trip it up.

## 0.60.0

**New**
- Switching profile shows their avatar and "Getting ready…" while their Home gets ready behind it
  (their Continue watching, library and rows), then fades into the finished page. Never more
  than about five seconds; anything slower carries on filling in afterwards.
- Kids profiles: much fuller rows. Films now count by their US rating too (many only have one),
  each row takes more titles, and series from kids' channels count as well. New rows: Because they
  watched…, Disney+ for kids, Netflix for kids, Little ones' series, Princesses and fairy tales,
  Animals, Dinosaurs and dragons, Superheroes (up to 12 only), Sing-alongs and Classic cartoons.
- Every kids row ends with See all: the whole lot in a grid that keeps loading as you go down.

**Fixed**
- Discover and Library: back from a title, you're on the card you opened (it used to jump to the
  top).
- Settings, Home on a kids profile explains that a kids Home is fixed (it looked editable but did
  nothing).
- Settings, Accounts, Debrid: "From phone" opens the phone page straight on Debrid.
- Christmas picks are worked out for each profile (a second profile got the first one's list).
- Messages pointing to Settings use the current names (Accounts, System, Playlists, Home).

## 0.59.2

**Fixed**
- Axon could close when switching to a profile with nothing in Continue watching yet (a new kids
  profile, for example).

**Changed**
- Settings: Right from a section always goes to the top of its list, not to whatever is level
  with the section you were on.

## 0.59.1

**Fixed**
- Back sometimes wouldn't leave the player (after pausing, for example). Two things could get in
  the way: the page underneath could take the remote's focus while the player was open (Home's
  Continue watching updating as you pause), and a safety net added in 0.58.0 could swallow Back.
  The player now keeps focus for as long as it's open, Back with nothing open leaves it straight
  away, and the safety net never touches Back. Films, episodes and Live TV.

## 0.59.0

**New**
- Kids profiles get a Home of their own: no add-on catalogues, just family films and series from
  TMDB. Their own Continue watching, Popular with kids right now, New for kids on your services,
  From Disney, Pixar, DreamWorks and Illumination, the season's picks, Animated favourites, Kids'
  series, Family film night, For little ones, Because you loved and their library. What they
  choose still plays through your add-ons, as before.
- An age limit for each kids profile (Settings, Profiles, edit the profile): films up to U, PG
  (the default) or 12; series made for children (and families, from PG). Home, Discover and the
  season's picks all keep to it.
- Collections on kids profiles show only the kid-friendly ones: family and animation franchises,
  Pixar, Studio Ghibli, DreamWorks Animation, Animated Classics and Family Christmas.

**Changed**
- New episodes on Home look like Continue watching: the show's wide picture with its logo, and
  "New · S2 E5" in the corner.

## 0.58.2

**New**
- Leave a title out of Your month (or Your year): on a card with posters (top series, your films,
  your biggest night), press Down, pick one with Left and Right, and press OK. The story works
  itself out again without it: hours, top lists, genres, the face you saw most and the biggest
  night. It's left out of that month and its year; your watch history stays as it is.

## 0.58.1

**Changed**
- Episodes on a details page work like a row on Home: every card the same size (the one you're on
  no longer grows and pushes the others along), the focus ring and glow showing where you are, and
  the row gliding along with the card you're on held at the left edge. Each card has its number,
  title and date (or Up next, Watched, time left) underneath, and the same marks as posters.

## 0.58.0

**New**
- Discover, in place of Movies and Series: films and series to find, from TMDB (your add-ons
  stay out of it). Films, Series or Both at the top, then rows: Trending this week, New on your
  services (Netflix, Prime Video, Disney+, Apple TV+, NOW, iPlayer and the rest, as offered in the
  UK), In cinemas now (On this week for series), Top rated, Feel-good, Hidden gems, Edge of your
  seat, Mind-bending, Cosy nights in, Epic adventures, True stories and Coming soon to cinemas.
  Several rows bring a fresh set each day.
- Filters on Discover: genre, decade, service, rating, length and order. Choose any and the page
  becomes a grid of everything that matches, loading more as you go down. Clear brings the rows
  back. Discover needs your TMDB key; children's profiles only see family titles.

**Changed**
- An episode's menu (hold OK on it): "Mark previous in this season as watched", and separately
  "Mark all previous as watched" (every earlier season too).
- In the player, Up from any button goes to the seek bar (and Up again closes the controls).

**Fixed**
- Your month and Your year: titles synced from Nuvio or Stremio showed as "tt" and a number with
  no poster. They now show their real names and posters.
- In the player, closing Subtitles or Audio (turning subtitles off, say) could leave nothing
  selected, so the remote did nothing. Focus now goes back to the button you opened it from, and
  if it's ever lost while the controls are up, any button brings it back.

## 0.57.1

**Changed**
- A clearer mark for what you've started: a slim bar in your theme's colours along the bottom of
  the poster, showing how far you got, with the next episode just above it for series. The tick
  (watched) and the heart (loved) sit side by side in one small capsule, top right, so the marks
  never cover each other. The same marks everywhere, collections included.
- A collection shelf added to Home goes near the top (just below Continue watching), not to the
  bottom.

**Fixed**
- Moving a row in Settings, Home: the list follows the row you're moving, so it no longer slides
  out of sight.
- Inside a streaming service, Up from "Series · Films" goes back to the poster you were on.
- Streaming cards: the service's logo no longer touches the "STREAMING" label and name.
- Collection rows on Home: hold OK for the row's settings (size, move, rename, remove), like every
  other row.

## 0.57.0

**New**
- Seek-bar pictures from Seekr. With your own Seekr key, skipping through a film or episode shows
  a picture of where you're heading. The pictures are ready-made by Seekr and downloaded as small
  sheets, so nothing is read from the film or worked out on the TV while you skip, and the player
  stays quick (4K included). Add the key from your phone (the setup page, Accounts, Seekr) or
  Settings, Accounts, Seekr, where it can also be switched off. Titles Seekr doesn't have show
  just the time. The key is stored encrypted and only ever sent to Seekr.

**Changed**
- The old seek-bar pictures (frames read from the film on the TV) are gone; they slowed the
  player down.
- Christmas picks are well-known Christmas films only: plenty of votes on TMDB, no horror and
  no series.

**Fixed**
- The Christmas row's warm glow fades out softly at the top and bottom instead of ending in a
  hard line.

## 0.56.3

**Fixed**
- Moving between the player's buttons is much lighter. The icons' soft shadows were a real blur,
  redrawn over the film every time focus moved; they're now drawn cheaply (they look the same).
  A button press no longer makes the whole player work itself out again, and neither does the
  check for intros and credits every half second.
- Up from the top of the player's controls closes them, in films, episodes and Live TV (it
  could land on nothing and then do nothing).
- Holding Right on the progress bar stops a second short of the end instead of finishing the film.

## 0.56.2

**Fixed**
- Christmas picks, Because you loved, For you and Hidden gems could go missing from Home. When
  Home opened, Axon asked TMDB about so many titles at once that it was told to slow down, and
  every title it was turned away for was then left out until the app restarted. It now asks a
  few at a time, waits and asks again when told to slow down, never remembers a failed request
  as an answer, and Home tries a missing row again a few times.
- The same thing could empty a Christmas collection (and other themed ones), stop some films in
  a collection opening or showing their tick, and thin out "Up next" suggestions after a film,
  Rate a few and More like this on details pages.
- Because you loved now tries your last few loved titles when the latest hasn't enough you
  haven't seen.

## 0.56.1

**Changed**
- The Glass style has been removed. Axon has one look again: the sidebar and panels as before.

## 0.55.0

**Improved**
- Details pages: the trailer stays where it always played again (top right); only Home's header
  moves it to the middle. The page still steps aside for it, leaving the title's logo.
- Streaming service cards: a dimmed wall of what's popular on each service, its logo glowing in
  the service's own colour, so they sit alongside the other collection cards.
- Christmas collections each have their own look and their own film's picture: Classics in warm
  vintage tones with film grain, Favourites with a red ribbon, Family Christmas with snow drifts,
  Comedies with a candy-cane edge.
- Inside a streaming service: "Series · Films" sits under the posters (the one you're on bright,
  the other greyed), so the posters are the same size as in every collection.

## 0.54.0

**New**
- Your month on Axon, and Your year: a story you step through with OK, like Spotify Wrapped. Hours
  watched (and how that compares with the month before), your top series and films, what you
  were into, the face you saw most, your biggest night, the latest you stayed up watching, your
  go-to channel, and your month in a sentence. It's ready in the first week of each month (a
  "Your November" button by the clock on Home), and the year's from mid-December. Library always
  has last month. Each profile has its own.
- Axon now notes how long things are on screen (films, episodes and live channels), kept on this
  TV, so the next ones are more exact; this first one is worked out from your watch history.

## 0.53.0

**New**
- Collections: an "In season" shelf that follows the time of year: Christmas from mid-November
  (Christmas Classics, Christmas Favourites, Family Christmas, Christmas Comedies), Halloween in
  October, Valentine's, Easter and summer.
- Collections: a "Streaming services" shelf: Netflix, Prime Video, Disney+, Apple TV+, Paramount+,
  NOW, BBC iPlayer, ITVX and Channel 4, each showing what's popular on it in the UK. A small "Show
  films" / "Show series" button inside switches between them (in-season collections have it too).
- Home: a seasonal row (Christmas picks from mid-November) with a fresh set every day, a few of
  the first places going to genres you like. It has its own touches: gentle snow over its
  heading, a warm glow and gold edges on its cards (Settings, Appearance, Seasonal touches).
  Switch it on, off or move it in Settings, Home.
- Spoiler shield (Settings, Playback): pictures of episodes you haven't watched are blurred and
  their stories hidden. Hold OK on an episode and choose "Show its picture and story" to see one.

**Fixed**
- Collection cards without pictures: they now use their films' backdrops, or a mosaic of their
  posters, and if a picture won't load the next one is tried. No more blank cards.

## 0.52.0

**New**
- A ring on posters for anything you're part-way through, filling up as you go (in the same
  corner as the tick). Series also show the episode that's next, like "S2 E4".
- Series get their tick once you've seen every episode that has aired (with your TMDB key), not
  only when marked watched as a whole.
- Settings, Accounts, Nuvio: "Pull everything again" brings your whole Nuvio history, watched marks
  and library across again.

**Fixed**
- Watched marks from Nuvio that were being missed now come across: series marked watched as a
  whole, and titles Nuvio keeps under a TMDB number (matched to their IMDb id through TMDB). The
  same goes for library items.

## 0.51.0

**Improved**
- Trailers on "Best" start more reliably and sooner:
  - only streams this TV can really play are chosen (its decoder is asked about the exact codec,
    profile, size and frame rate), and HDR versions are skipped (they can't show behind the page);
  - YouTube's other servers for the same file are tried at once and the quickest one is used;
  - 1440p and 4K trailers gather a few seconds before starting, so they don't stop straight away.
- Trailer quality is now a choice of 1080p, 1440p or 4K (Settings, Appearance). "Best" becomes 4K.

## 0.50.0

**Improved**
- Details pages play their trailer like the Home header now: once it's playing, the page steps
  aside and only the title's logo stays, top left at full brightness, while the trailer moves to
  the middle with just a slight fade at its edges. Any button brings the page back.
- The trailer's move to the middle is smoother (a slow, gentle glide that only moves and scales the
  picture) and its edges fade more softly on every side, on Home and details pages.
- The sound on/off hint and Up shortcut are gone from details pages (trailer sound is still in
  Settings, Appearance).
- In the player, Up from the top of the controls puts them away, the same as Back (films, episodes
  and live TV).
- Films and episodes gather a few more seconds of video before they start (and after a stall), so
  they don't stop to buffer straight after starting; live channels still start as quickly. (Back,
  done safely this time, and every build now checks the app opens before it's released.)

**Fixed**
- On Collections, Back from further along a shelf goes back to its first collection, instead of
  opening the sidebar.
## 0.49.1

**Fixed**
- 0.49.0 wouldn't open: its new start-up buffer for films stopped the player being created. Taken
  out for now.

## 0.49.0

**New**
- Trailers can start straight away: Settings, Appearance, Start after, "Straight away".

**Improved**
- When a trailer plays in the Home header, the details disappear completely and only the title's
  logo stays, at full brightness in the top left. The trailer moves to the middle of the screen,
  larger, with just a slight fade at its edges.
- Films and episodes gather a few more seconds of video before they start (and after a stall), so
  they don't stop to buffer straight after starting. Live channels still start as quickly.

## 0.48.0

**New**
- A cleaner, calmer Settings: nine sections with small icons (Subtitles joined Playback; Updates,
  Phone setup and checks are under System). Each setting is one line with its value on the right,
  grouped under small headings, and what the setting you're on does appears at the foot of the
  page instead of under every row. Shorter names throughout, and smaller switches.
- Accounts is a short list (Simkl, Stremio, Nuvio, TMDB, MDBList, Debrid) showing whether each is
  connected; open one to set it up.

**Improved**
- One look across the whole app: a small set of text sizes and weights used everywhere (less bold,
  slightly smaller), the same rounded corners for panels and pop-ups, and steady button text.

## 0.47.0

**New**
- Zapp is now Axon. A new logo: the play button sliced into four by an X, with "axon" beside it
  and its x in the theme's colours. On the TV's apps row (new banner and icon), the opening, the
  sidebar, loading screens, What's new, About, the phone setup page and everywhere the app
  mentions its name. It updates over Zapp, so your profiles, add-ons and sign-ins all stay.
- A new opening: the four pieces fly in and snap together with a flash, the name slides out and a
  gleam passes over the logo.

## 0.46.0

**New**
- A new Zapp logo: a soft play button with a lightning spark through it, and new "zapp" lettering.
  It's on the TV's apps row (a new, sharper banner and icon), the opening, the sidebar, loading
  screens, What's new, About and the phone setup page.
- A new opening: the spark spins into place, the bolt strikes through it, the name slides out and
  a gleam passes over the logo.

**Improved**
- The opening and the loading spark are smooth: their shapes are made once instead of every frame,
  and Home starts loading just after the logo has settled, so they no longer stutter.

## 0.45.0

**New**
- Glossy cards: a soft, still gloss over the top of every poster and card, like light on glass,
  a touch brighter on the one you're on. Settings, Appearance, Card style (with Corners and Names
  under posters, which moved there too).

**Improved**
- Rows further down Home, Films and Series are got ready in the background (their cards and the
  first pictures), so they're already there when you scroll to them, with no loading cards.

## 0.44.0

**Improved**
- Smoother scrolling: while you're moving around, the slow zoom on artwork and the glow's pulse
  hold still (they carry on when you rest); holding a direction glides quicker and evenly, and
  the header waits until you let go; cards appear without a fade.
- The first card in a row no longer has its focus glow cut off on the left.
- Settings, Updates and about: "Show frame rate" puts a small counter at the top of the screen
  (frames per second, and slow frames), to see how smoothly things run.

**Fixed**
- No trailer plays behind What's new (or Rate films).
- Collection pages: the posters no longer jump in size as you move between films.

## 0.43.1

**New**
- Night mode (replaces Volume boost in the player's options): loud moments are held down and
  quiet ones brought up, so speech stays clear at low volume. It works on the box's own sound,
  not when Dolby or DTS is passed straight to an amplifier.

**Improved**
- Continue watching: a thinner, sleeker progress line and smaller "time left" text.
- Player: the title or logo sits closer to the seek bar.

## 0.43.0

**Improved**
- Frame rate matching, rebuilt: Zapp now finds the film's real frame rate before it plays (from
  the start of the file, telling 23.976 from 24 by the timing of its frames), usually while you're
  still on the details page and the source is got ready. When you press Play it switches the TV,
  waits for it to settle ("Matching your TV to the film…"), and only then starts: no stutter at
  the start and no judder from the wrong refresh rate. If the rate can only be found once playing,
  the film is held while the TV switches.
- Match frame rate has three choices: Off, At the start, or At the start and back when you stop.
  If your box's own "Match content frame rate" setting would block it, Playback settings says where
  to change it.
- A small note shows what the TV switched to, and Stream info shows the film's frame rate (and
  whether it was measured) and what the TV is showing.

## 0.42.2

**Improved**
- Collections page: the shelf you're on sits neatly at the top; the edge of the shelf above it
  no longer peeks in.

## 0.42.1

**Improved**
- Collection pages just play the theme tune, with no tune name or "Change tune" line, and the
  posters are back to full size (a little bigger, in fact).

**Fixed**
- Collections page: Left into the sidebar and Right back out work properly, and you come back to
  the collection you were on.

## 0.42.0

**New**
- Collection theme tunes now come from the official 30-second previews on Apple Music and Deezer
  (looping softly), with the full YouTube tune only as a fallback. Under the collection's name a
  small line shows what's playing (or why nothing is), and "Change tune" (Up from the posters)
  lets you hear the other matches and keep the one you like, or go back to Zapp's pick.
- Collections: hold OK on any collection to pin it to the front of Your collections, remove it
  from there, move its shelf up or down, hide the shelf, or add the shelf to Home.
- Settings, Home screen, Collections layout: every shelf, to show or hide and put in order.
- Home layout is redesigned: "On Home" in order, then "Not on Home" grouped by where rows come
  from, one slim line each. OK on a row: Move (Up/Down, OK to drop), Rename, Size, Shape,
  Top 10, Remove from Home; on a row not on Home: add it to the top or bottom. Reset Home to the
  default at the end.
- Rename rows from Home too: hold OK on a card, Row settings, Rename.

## 0.41.3

**Fixed**
- Theme tunes (and some trailers): when YouTube answers the iPhone-style request, Zapp now plays
  its HLS stream, which downloads without the extra token its separate files need. Theme tunes play
  sound only, without fetching any picture.
- Collections page: the big title and the shelf names are no longer cut off at the top.
- Test trailers also checks that the files actually download, and lists what each way of asking
  YouTube said.

## 0.41.2

**Fixed**
- The tops of Library and Collections cards are no longer cut off.
- Smoother, quicker scrolling: focused cards no longer jump up and grow (they keep a soft
  shadow), and rows and pages scroll a little faster.
- Home: the title and text only step back once the trailer is actually playing, not as soon as
  it's asked for.

## 0.41.1

**Fixed**
- Down between rows on Home, Films, Series and Collections works again (the new card lift was
  confusing the remote's direction search).
- Collection pages: the poster you're on is no longer cut off at the top.

## 0.41.0

**New**
- Seek previews: while you seek a film or episode, a picture from that moment appears above the
  playhead, with the time and the part you're in (Intro, Recap, Credits).
- Paused, press Down: the parts of it to jump to, the sound and subtitles in use, and who's in it.
- "Skip intro" is now a slim pill that slides up, with a ring that empties as the intro runs out.
- Live TV: press Right while watching for now and next on the channels around this one; Up and
  Down move, OK switches, Left closes.
- Appearance, Look: True black (for OLED), Title lettering (Cinematic, Clean modern, Bold
  condensed), Card style (Rounded, Square, Rounded with border), Names under posters, and Glow
  strength (Subtle, Normal, Vivid).

**Improved**
- Home: a few seconds into a trailer the text steps back and the picture grows; move and it all
  comes back.
- Title logos almost everywhere (Cinemeta's logos fill in where the add-on and TMDB have none).
- Cards lift slightly with a soft shadow when focused.
- Details: seasons as tiles with a still and how much you've watched; episode stills slowly pan
  when you rest on them; 4K, Dolby Vision or HDR and Atmos badges from the sources found; round
  cast photos with who they play.
- TV guide: the "now" line glows in the theme's colours, programmes on now are tinted, and sport
  is tinted green.
- Sidebar: your profile sits at the top, and Library gets a dot when there are new episodes.
- Pages change with a soft slide and fade; details and Collections show their shape while loading.

## 0.40.1

**Fixed**
- Back now closes the full-screen trailer.
- Trailers start sooner: the lookup asks YouTube several ways at once with shorter waits, the
  trailer is fetched as soon as a details page opens (so Trailer is ready when pressed), and play
  begins after half a second of video instead of a few seconds.
- Collection theme tunes are fetched while the collection's card is focused, so they start as the
  page opens.

**New**
- Settings, Updates and about: "Test trailers" checks that trailers and theme tunes can play in
  Zapp's own player, and says what YouTube answered if not.

## 0.40.0

**New**
- Trailers now play in Zapp's own player instead of a YouTube page: sharper (up to 4K with
  Trailer quality on Best), sound in step with the picture, no YouTube buttons, and they fade in
  only once the first frame is ready. Black bars inside a trailer are zoomed away. Trailers are
  looked up the moment a title is focused, so they're ready when the wait is over. If YouTube
  won't play along, the old web player takes over.
- Details pages: the trailer starts while you rest on Play and stops when you press anything;
  rest on Play again to bring it back. While it plays, Up turns its sound on or off.
- The Trailer button opens a full-screen trailer with controls: OK pauses, Left and Right go back
  and forward 10 seconds.
- Collection theme tunes play through Zapp's player too, so they're more reliable.
- Collections has its own place in the sidebar, with a large centred header for the collection
  you're on. It shows once your TMDB key is added (Settings, Home screen to switch it off).
- Live TV has tabs: Channels, TV guide and Sports (Guide and Sports have left the sidebar).
  It always opens on Channels.
- Settings, Home screen: "Rate films and series", to rate more whenever you like.

**Improved**
- Rows: focus moves along the cards on screen until it's about halfway across, then the row
  slides, so you always see what's coming. At the ends, focus goes all the way to the first or
  last card.
- Library always opens on Films; tabs are Films, Series, All, Loved.
- For you starts after 5 ratings; Rate films shows how many you've done and a clear Done.
- Home shows only the IMDb rating; details pages show every score with the sites' logos.
- Fixed: focus could freeze in Rate films after rating something.

## 0.39.3

**Fixed**
- Rate films: focus could freeze after rating something (Home underneath took it). Home now never
  takes focus while Rate films or What's new is open, and Rate films puts focus back on the card
  you were on if anything takes it.

**Improved**
- "For you" waits until you've rated three things; until then Home shows "Rate a few more" with how
  many you've done.

## 0.39.2

**Improved**
- Home, Films and Series: the picture (and trailer) at the top sits higher and whole, so less of
  it is hidden behind the rows.

## 0.39.1

**Improved**
- Details pages: Like, Love and Dislike moved to the second page, beside Play and Mark as watched
  (for series, beside Credits).
- Black is now one of the custom theme colours.

## 0.39.0

**New**
- What's new: after an update, Zapp shows what changed (once). Open it again any time from
  Settings, Updates and about.
- New settings get a small dot until you've moved over them, and so do their section and group,
  so nothing new gets missed.
- The phone page shows what's connected on each account tab (a green dot on connected ones).
- Rate what you've watched: Rate films now shows the films and series you've finished (and series
  you've seen a few episodes of), instead of popular films.

**Improved**
- Live TV controls: play, pause, back and forward sit in the middle, always in the same place;
  channels on the left, audio, subtitles, favourite and info on the right. Paused, the controls
  stay up.
- Down from the Search and Settings buttons goes back to the page (Continue watching on Home).
- Back while you're along a row goes to the start of that row first.
- Details pages: IMDb sits in the year, runtime and genre line as text; every score (IMDb, Rotten
  Tomatoes, audience, Metacritic, Letterboxd) is on the next page with small badges.
- Rating buttons are just white icons, no circles.
- Collection pages: the title and story are centred, and the theme tune now plays.

## 0.38.0

**New**
- Collections now cover every major franchise on TMDB, not just ones you've started, on shelves:
  Your collections, Finish what you started, Superheroes, Action and adventure, Sci-fi, Fantasy,
  Horror, Animation and family, Comedy, Crime and thriller.
- Studio collections (Pixar, Studio Ghibli, A24, Marvel Studios, Lucasfilm, DreamWorks Animation,
  Blumhouse), decades ('70s to 2010s) and themes ('80s Action, Modern Horror, Space Adventures,
  Westerns and more), all in the same showcase in release order. Only franchises play a theme tune.
- Any collection shelf can be added to Home (Home layout, "Collections: …").
- The catalogue is found once and refreshed weekly.

**Improved**
- Film and series titles use a more cinematic typeface (Cinzel).
- The collection showcase sizes its posters to the screen so they no longer cover the story.
- Library cards without a poster from the add-on now fall back to another poster source.

## 0.37.0

**New**
- Ratings: Dislike, Like or Love any title, from the long-press menu (Rate), the details page
  (next to the library button), or the end screen ("How was it?"). Press again to clear.
  Kept per profile, and sent to Simkl when it's connected (Love 10, Like 8, Dislike 3).
  Loved titles get a tiny heart on their cards.
- Your taste: Zapp learns the genres, actors and directors you love (and don't) from your ratings
  (with your TMDB key), and uses it for:
  - New Home rows: "For you", "Because you loved …" and "Hidden gems for you" (Home layout to move
    or hide them).
  - A "% match" on details pages.
  - End-screen suggestions skip what you disliked.
- Things you dislike move to the back of catalogue rows.
- Library: a "Loved" tab, and "Rate films": popular films to rate quickly (OK cycles Like, Love,
  Dislike, clear). Home shows a "Rate a few films" card until you've rated some.

## 0.36.0

**New**
- When a film's credits start (or the latest episode of a series), it shrinks to a small window
  bottom right, still with sound, and something to watch next fills the screen:
  - The next film in its collection first (if you haven't seen it), then titles people also
    watched, skipping anything you've watched. Left and Right move between them.
  - Its colours and backdrop, then its trailer (muted) after a moment; why it's suggested, logo,
    scores and story, with Play and Details. Its sources are fetched while you look.
  - OK on the small window (or Back) goes back to full screen. If there's a scene after the
    credits, it goes full screen just before it. When the credits end, you're back on the details page.
  - Settings, Playback: "Suggest something when a film ends" (on). Needs your TMDB key.
- Blurred colour backgrounds: details pages, collections and the end screen sit on a soft wash of
  the title's own colours.
- Episode ratings: each episode card shows its rating (TMDB) as a tiny number in the corner.

## 0.35.0

**New**
- Sports (in the sidebar, under TV guide): follow any teams, in any sport (Your teams, then search).
  See their matches live now, coming up and recent results, with badges and scores, from
  TheSportsDB. OK on a match finds it in your TV guide and plays the channel it's on (or tells you
  when and where it starts; if several channels show it, you choose).
- Home: a "Your teams" row with matches live now or in the next 24 hours (Home layout to move or
  hide it).
- Works with TheSportsDB's free key; your own key (Patreon) can be added on the phone page's
  Sports tab for fuller data. Not shown on Kids profiles.

## 0.34.0

**New**
- Smarter search:
  - "Best matches" first: the top results from all your add-ons in one row, ranked by how well
    the title matches, then what's in your library, what you're watching or have watched, and rating.
  - People (with TMDB): actors and directors matching your search; pick one to see their films
    and series.
- Details page, cast: OK on someone's photo searches for them.

## 0.33.0

**New**
- Pause and rewind live TV, up to 5 minutes (Settings, Live TV; on by default). Zapp keeps a rolling
  copy of the channel you're watching on the TV, so you can pause, go back 10 seconds (hold for 30),
  move forward again, or jump back to live. The controls show a bar of the last 5 minutes, and the
  channel shows how far behind live you are. The remote's rewind and fast-forward keys work too.
  The copy is deleted when you change channel or leave the player. Channels sent as HLS playlists,
  or that won't play this way, play directly as before (without rewind).

## 0.32.0

**New**
- Ratings at a glance (with your own free MDBList key, added on the phone page's new MDBList tab):
  IMDb, Rotten Tomatoes critics and audience, Metacritic and Letterboxd on details pages, and
  Rotten Tomatoes beside the year on Home. Green or red where the score means fresh or not.
- Franchise collections (with your TMDB key): Library, Collections, for any franchise you've saved
  or watched a film of. Each opens as a showcase:
  - The page takes on the colours of the artwork, with the films' backdrops drifting behind.
  - The films stand in release order as a cover-flow of large posters: the one you're on lifted
    forward with a reflection, the rest turned away. Ticks on the ones you've seen, "Next to watch"
    marked, and a timeline of dots underneath.
  - Its theme tune plays softly (from ThemerrDB, when it has one), fading in, and stops when you
    open a film. Settings, Appearance: Collection theme music and its volume.
  - "Show/Hide collections" in Library; a "Your collections" row can be switched on in Home layout.

## 0.31.0

**New**
- Subtitles for films and series have their own settings, separate from live TV (Settings,
  Subtitles: on/off for each). In the player, Subtitles, "Timing and look":
  - Sync: earlier or later in 0.1 s steps, kept for that title. Add-on subtitles move either way;
    subtitles inside the video can be moved later.
  - Font (Default, Sans, Serif, Condensed, Typewriter), Bold, Style (drop shadow, outline,
    outline and shadow, dark box, plain), Size and Position, with a live preview.
- Sources that learn: Zapp notes how each add-on and release group plays on this box (how fast
  it starts, failures, switching away soon after) and lists reliable ones higher within the same
  quality; very unreliable ones sink. "Reliable" and "Often fails" show in the sources list.
  Kept only on this TV; Settings, Playback, "Sources that learn" to start over.

## 0.30.0

**New**
- Faster Play: a details page starts fetching the sources for what Play would start (the film, or
  your next episode) while you read it. After a few seconds there, with autoplay on, it also gets
  the debrid link ready for the source autoplay would choose, so Play goes almost straight to the
  picture. Links are thrown away after 10 minutes and fetched fresh.
  Only cached sources are prepared (no download slot used); if none is cached, Play works as before.
  Settings, Playback: "Get ready while I browse" (on by default). Prepared titles appear in your
  debrid service's list, as they would after pressing Play.

## 0.29.0

**New**
- Home starts instantly: catalogue rows are kept on the TV and shown straight away, then quietly
  refreshed in the background for next time.
- Live TV player:
  - The quality badge (UHD, FHD, HD, SD, from what's actually playing) sits by the channel name,
    with a quiet line of what's playing (HDR, audio, frame rate) under the programme.
  - Controls are small icons like the film player: play/pause, channels, last channel,
    "Watch from the start" (when the channel has catch-up), audio, subtitles, favourite, info.
  - The Zapp loader replaces the spinner while a channel buffers.

## 0.28.0

**New**
- Title logos on the details page (and its slim header) instead of lettering, when there is one.
- Player: the logo (or title) sits bottom left above the seek bar, with the episode and a quiet
  line of what's actually playing: resolution (4K, 1080p…), HDR10 / Dolby Vision / HLG, the audio
  (Dolby Atmos 5.1, DTS…) and frame rate. The clock and "Ends at" stay top right.
- Paused view: pause and leave it, and the picture dims while the logo, episode, story and what's
  playing appear above the seek bar. Any button brings the controls back.
- Up next card with the next episode's picture always appears at the credits. "Play the next
  episode automatically" (Settings, Playback) decides whether it counts down or waits for you.

**Fixed**
- The seek bar and progress lines were hard to see in Monochrome; they're near-white there now.

## 0.27.1

**Fixed**
- Back out of a film to its details page and the remote stopped working there: the page behind
  was taking focus. Details pages now keep it, and if focus is ever lost Zapp gives it back.
- Sidebar: it opens only when you go to it (Left from the page, or Back). If focus lands on it by
  accident (something closing under the remote), it goes straight back to the page and stays shut.
  Right always closes it.
- Switching the TV's resolution (resolution matching) no longer restarts Zapp.

**Changed**
- Player options are small icons now (audio, subtitles, sources, picture, boost, info, next
  episode); the one you're on is named, with its setting, just above the row.
- The starting screen uses the title's large background picture, dimmed.

## 0.27.0

**New**
- Frame rate matching (on by default) and resolution matching (off by default): Settings, Playback,
  Display matching. The TV switches to the film's frame rate (and, if you want, its resolution)
  while it plays, and back afterwards.
- Library: All, Films and Series tabs, and sorting by Date added, A–Z, Year or Recently watched
  (both remembered). Missing posters and "tt…" names are filled in from your add-ons or TMDB.

**Changed**
- Sleeker player controls: no panels or circles, just icons and words with a soft shadow over a
  gentle fade; a theme-coloured underline shows focus; the title in poster lettering at the top.
- New seek bar: thin theme gradient that thickens when selected, with a time bubble that follows
  it and time left on the right. Controls hide after 5 seconds.

## 0.26.2

**Changed**
- Up from the top row (Continue watching) goes to the Search and Settings buttons beside the clock.
- Those buttons are just the icons now, with a soft drop shadow (no circles).

## 0.26.1

**Fixed**
- Back out of a title (or the sources list) opened the sidebar: focus now goes straight back to the
  card you were on.
- The opening animation now lasts until Home has actually loaded (about 2.5 seconds at least).

## 0.26.0

**Fixed**
- Live TV and the TV guide were blank: their background picture was taking up the whole page and
  pushing everything off screen. It now sits behind the page.
- The sidebar closes whenever focus leaves it (including from the profile button), and Right always
  leaves it, back to where you were, even if the page is still loading.
- Focus glow: one smooth, blurred halo (no more lines), and it's no longer cut off above and below.

**New**
- Search and Settings buttons beside the clock (press Up from the top of a page). In the sidebar,
  Search sits under Home and Settings stays at the bottom.
- Nuvio: "Nuvio is the source for Continue watching" (Settings, Accounts and sync, Nuvio) makes the
  row show exactly what Nuvio's does, in the same order.

**Changed**
- Progress bars use your theme's colours everywhere, including the player's seek bar.
- Continue watching and New episodes are always wide cards; New episodes shows "New · S2 E3"
  bottom right, like the time left on Continue watching.
- Zapp opens on the first Continue watching card (after the opening animation or choosing a profile).

## 0.25.0

**New**
- Hold OK on any title (Home, Movies, Series, Library, Search, More like this) for a menu: add to or
  remove from your library, mark as watched or unwatched, and Row settings, which open in place.
  On Continue watching it also offers "Remove from Continue watching", and "Mark as watched" marks
  that episode so the next one becomes Up next.
- Details page, episodes: hold OK on an episode to mark it watched or unwatched, mark everything
  before it as watched, mark the whole season, or play it from the start.
- Films get a second details page for the story: the full synopsis, key facts and Mark as watched.
- A tiny white tick (in your theme's colours) on films and series you've watched.
- New loading animation: the Zapp mark draws itself, then rests with a sweep of light and a glow in
  the poster's colours, with a fun line underneath that changes every few seconds.
- An opening animation with a short chime while Home loads (Settings, Appearance: Startup sound).
- With a TMDB key: official trailers (often 4K), title logos and clean backdrops where add-ons
  have none (this also fills Continue watching cards that had no picture).
- Trailer quality setting: Best (up to 4K) or Auto for slower boxes.

**Changed**
- All wide cards (landscape rows and Continue watching) share one shape and size; Medium is the
  size Continue watching used to have on Small.
- Watched marks sync to Nuvio.

**Fixed**
- YouTube's play/pause and skip buttons no longer appear over trailers.
- Trailer sound now starts only when the picture appears, and plays in step with it.

## 0.24.0

**New**
- Nuvio sync, both ways (Settings, Accounts and sync, Nuvio; sign in on the phone page's Nuvio tab).
  Uses Nuvio's own server API: the server is found through its public discovery document, so
  self-hosted Nuvio servers work too.
  - Each Zapp profile links to one Nuvio profile.
  - First connection merges both sides (newest wins, nothing is deleted), then only changes move:
    Nuvio's change feeds come in (including removals), and what you watch, add to your library or
    remove from Continue watching goes back.
  - Pulls when Zapp opens, on profile switch, when you come back to Zapp and every 30 minutes;
    sends while you watch (about once a minute) and straight away when you pause or stop.
  - Changes made offline wait in a queue and are sent later.
  - Films and episodes with IMDb ids only; live TV and replays are never sent.
  - Only the Nuvio session is kept (encrypted, per profile); the password is used once.

## 0.23.0

**Fixed**
- Player controls (and every key) didn't work when a film was started from a details page: the
  details page kept hold of the remote. It now lets the player take over.

**New**
- TMDB (optional, with your own free key; Settings, Accounts and sync, or the phone page's TMDB tab):
  cast photos, the age rating, network and creators, writers and music, and a tagline on the title
  page; reviews on the cast page; and a fourth page with "More with" the lead actor and "People also
  watched" (the one you're on opens wide), above More like this.


## 0.22.1

**Changed**
- Continue watching cards: wider, with the show's own artwork and logo bottom left, the episode and
  time left bottom right ("S1 E5 · 46m left") and a thin progress line along the bottom edge.
- Titles that came through sync with only their id ("tt…") now show their real name and logo.
- New episodes: a small, quiet "New · S2 E3" line on the card instead of a coloured badge.


## 0.22.0 (new details page, same source)

**New**
- Details page in three pages you move down through:
  1. The title: artwork, poster lettering, a one-line tagline, facts, and the actions along the
     bottom (Play, Trailer with sound, library, start over, sources), "Ends at" and some of the cast.
  2. Episodes (series): the episode you're on fills the page with its picture and story; season tabs,
     a thread joining the season's episodes (watched ones filled), and cards that grow when chosen.
  3. Cast with photos (when the add-on has them) beside the credits, then More like this, under a slim
     header that keeps the title in view.
- Same source when resuming (Settings, Playback, on by default): autoplay tries the source you used
  last time first; for the next episode, the same release (binge group), then the same add-on at the
  same quality.


## 0.21.0 (Live TV redesign)

**Changed**
- Live TV: the programme on the channel you're resting on fills the background softly (and tints the
  glow). The preview is larger, with the channel's logo, quality and favourite on one line, the
  programme now on with time left and its description, and the next three programmes under "Later".
- TV guide: the selected programme's picture sits softly behind the top of the page, with a larger
  picture and title in the information panel.


## 0.20.0 (skip intro)

**New**
- Skip intros and recaps, using IntroDB's community timings (introdb.app) for titles with IMDb ids.
  A "Skip intro" / "Skip recap" button appears already selected, so one press of OK skips; or choose
  "Skip by itself" in Settings, Playback.
- When the end credits start (and there's no scene after them), the next-episode countdown begins
  early, with "Keep watching" to stay for the credits.
- Intro, recap and credits are marked on the seek bar.


## 0.19.0 (new search)

**New**
- Search has its own on-screen keyboard (letters, numbers, space, delete, clear), so the TV's
  keyboard never pops up. A real keyboard, or a remote with letters, types straight in too.
- Suggestions as you type: matching titles and channels, and your recent searches; pick one to search
  for it.
- Recent searches (per profile) when the box is empty.
- Voice search with the microphone key, on TVs that have speech recognition.
- Results in the new style: films and series as posters with titles, then channels, then the guide.


## 0.18.0 (player)

**New**
- Picture: Fit, Fill (covers the screen, cropping the edges) or Stretch, from the player controls.
- Boost: louder, clearer sound for quiet films, from the player controls.
- If a source stops working (and autoplay is on), Zapp switches to the next one by itself and carries
  on from where you were.


## 0.17.1

**New**
- Live TV quality badges: UHD, FHD, HD and SD from channel names, and the real picture size once the
  preview is playing.

**Fixed**
- Trailers fill their space with no gap, are zoomed enough to hide YouTube's title bar and logo, and
  only show while actually playing (never paused, loading or start-up overlays).
- Continue watching titles without pictures (often ones synced from Simkl or Stremio) now get their
  artwork from your add-ons.


## 0.17.0 (smarter Home)

**New**
- Up next: finish an episode and the next one appears at the front of Continue watching, marked
  "Up next"; choosing it starts that episode.
- "Because you watched …": titles from your catalogues that share genres with what you watched last.
- New episodes: series in your library with an episode out in the last 10 days that you haven't seen,
  with a NEW badge.
- Your library as a row on Home.
- All of these can be resized, moved or hidden like any row (hold OK, or Settings, Home screen).


## 0.16.0 (catch-up)

**New**
- Catch-up: on channels where your provider keeps past programmes, earlier shows in the TV guide are
  marked "↺ Replay" and play from the start in the film player (pause, rewind, skip). Works with Xtream
  providers that offer it and M3U playlists with catch-up information.
- Live TV categories match the new look: the open category has a small bar in your theme's colours.


## 0.15.0 (two-way sync, accounts per profile)

**New**
- Stremio now syncs both ways: when you pause or stop, where you got to goes to Stremio's Continue
  watching (and finished titles are marked watched); adding to or removing from your library here
  does the same in Stremio.
- Each profile has its own Simkl and Stremio accounts. Your existing sign-ins stay with your first
  profile; sign in on another profile to sync that one.


## 0.14.0 (subtitles from add-ons, steadier navigation)

**New**
- Subtitles from your subtitle add-ons (OpenSubtitles and others): they're fetched while the sources
  load and appear in the player's Subtitles menu, labelled with language and add-on. Your subtitle
  language and English are offered, English first unless you chose another.

**Fixed**
- Trailers never play under a film or the live player, stop when a details page covers Home, and
  stop when Zapp goes to the background.
- Back on Home, Movies and Series first returns to the top row, then to the sidebar.
- Back in Settings first returns to the section list.


## 0.13.2

**Changed**
- Colour from artwork now tints the whole screen's glow, sidebar included, and the sidebar's
  selection bar takes the title's colour too, so the sidebar matches the page.
- The header artwork fades out itself (instead of being covered with page colour), so it blends
  evenly into the glow behind it.


## 0.13.1

**Changed**
- Ranked landscape cards: a small number with a soft drop shadow, and the title logo kept tiny in the
  bottom right.
- Trailers: choose when they start (2, 4, 8 or 15 seconds) and whether they play with sound
  (Settings, Appearance, Trailers and motion).
- Settings switches are clear on every theme: On is a coloured track, Off an empty outline, with the
  words On and Off beside them.

**Fixed**
- Opening Settings from the sidebar now always moves into Settings, so the sidebar closes.


## 0.13.0 (faster, tidier settings)

**Faster**
- The app is now optimised when it's built (R8) and ships its startup profiles, so scrolling and
  screens are noticeably quicker, especially on slower TVs. The download is smaller too.
- Cheaper drawing for Home rows, no blur behind the sidebar, trailers start after 4 seconds, and a
  "Moving artwork" switch (Settings, Appearance) for TVs that still feel slow.

**Settings**
- One "Phone setup" page holds the phone code; everything else sends you there, on the right tab.
- Long pages fold into sections you open and close (Accounts, Appearance, Playback).
- Theme tiles fit the page, so Custom is reachable.

**Phone page**
- Redesigned: Playlist, Add-on, Accounts (Stremio, Simkl, Debrid) and Help, with clearer forms.

**Top 10**
- "1" stays in view. Ranked rows can be landscape too, with the number set into the left of the
  picture. Hold OK on a row: Cards (Posters or Landscape) and Ranked (Off or Top 10).


## 0.12.1

**New**
- Stremio sync (Settings, Accounts and sync): sign in on your phone (Zapp keeps only Stremio's sign-in
  key, never your password) and your Stremio library and Continue watching come into your first
  profile, when Zapp opens and every 30 minutes, or with Sync now.

**Fixed**
- Home: text from the row above no longer shows under the synopsis, and the edge of the previous
  card no longer peeks out to the left of the focused one.
- Home header titles without a logo sit on one line, sized to fit, instead of wrapping oddly.
- Details page: the Details block now comes before More like this when you scroll down.
- Home header: no cast line, so the synopsis gets three lines.
- "Add profile" is now a full row at the top of Settings, Profiles, so it's easy to reach.


## 0.12.0 (polish)

**New**
- Colour from artwork: the background glow takes its colour from the title you're on (Settings,
  Appearance).
- Artwork slowly drifts (a gentle zoom and pan) on Home, Movies, Series and details.
- Trailers: after a moment on a title, its trailer plays silently behind the header (Home, Movies,
  Series) and on the details page. It only appears once it's actually playing. Switch off in
  Settings, Appearance.
- Top 10 rows: big outlined numbers beside the first ten posters. Your first "Top" or "Trending"
  catalogue becomes one automatically; hold OK on any row to choose Posters, Landscape or Top 10.
- Genre chips on Movies and Series: choose one and a row of that genre appears below.
- Loading shimmer instead of blank boxes while rows load.
- Frosted glass: the page blurs behind the open sidebar and behind dialogs (Android 12 and newer).
- Clock (and your profile, with more than one) in the top right of Home, Movies and Series.
- Buttons and cards dip slightly when you press OK.


## 0.11.1

**Fixed**
- Right from the sidebar always returns to where you were on the page.

**New**
- Custom theme (Settings, Appearance): pick your own two colours.
- Smoother motion: pages fade and settle in when you switch, details glide in and out, artwork fades
  in as it loads, and the focus outline fades rather than snapping.

**Changed**
- Monochrome uses true black.


## 0.11.0 (profiles)

**New**
- Profiles (Settings, Profiles): each has its own Continue watching, library and Home rows, a name
  and a colour. Everything watched so far belongs to your first profile, which is the one Simkl syncs.
- "Who's watching?" when Zapp opens (switch it off in Settings, Profiles), and a profile button at the
  bottom of the sidebar to switch at any time.
- Optional four-digit PIN per profile, asked when switching to it (remote number keys or the on-screen
  pad).
- Kids profiles: only titles marked animation, family or kids (never horror, thriller, crime or war),
  no Live TV or guide, no channels in search, and Settings asks for the main profile's PIN if it has one.


## 0.10.3

**Fixed**
- Left and Up could jump to the sidebar (or to the hidden page underneath) instead of moving to the
  previous card or row. The card before the one you're on, and the row above, are now always laid
  out (just hidden), so the move always lands where you expect. Details, episodes and sources keep
  focus to themselves, and Up on the top row of Home stays put.


## 0.10.2

**Changed**
- Card sizes and row spacing are back to how they were in 0.10.0.
- Home, Movies and Series header: a compact block low in the header, just above the rows, set in from
  the sidebar and a third of the screen wide. Every part has a fixed size, so nothing moves as you go
  between titles. The synopsis no longer runs across the whole screen.
- Series details: one button per season. Choosing a season opens its episodes over the page, with
  large episode cards and the focused episode's story below; Back returns to the seasons.

**Fixed**
- Continue watching could stay empty when a title had more than one progress record; it now picks
  the latest unfinished one. Settings, Home screen shows how many titles are in progress.


## 0.10.1 (refinements)

**Fixed**
- Up (and other moves) sometimes did nothing, including on the details page: focusing some buttons
  and menu items rebuilt them and dropped focus. Focus now stays put.

**Changed**
- Home, Movies and Series: the header shows the title's logo again, and is smaller. Its parts stay in
  fixed places, so moving between titles only changes what's shown, never where it sits. Smaller
  cards and row titles.
- Details page: smaller, finer type with more of the picture showing; poster lettering for the title.
- Focus matches your theme: buttons light up in a tint of the theme, and cards get a theme-coloured
  outline. Settings, Appearance: outline thickness (thin, medium, thick) and a pulsing glow (on/off).


## 0.10.0 (minimal look, themes, new details page)

**New**
- Themes (Settings, Appearance): Aurora (blue into pink, the new default), Ocean, Sunset, Emerald and
  Monochrome. The whole app recolours straight away.
- Details page redesigned: the artwork at full strength, with the title in large poster lettering and
  everything pinned along the bottom. One line of facts, a sleek play button that shows how far you
  got, and quieter buttons beside it. Series show minimal season tabs and episode cards below.
- Scroll down on a details page for "More like this" (from your catalogues, matching genres) and the
  full details: release, runtime, genres, rating, director, cast and description.
- New sidebar: slim icons floating over the page with a small gradient bar for where you are; it opens
  with labels over a soft fade.

**Changed**
- A more minimal look throughout: thinner outline buttons, quieter text, and a soft blue-to-pink glow
  instead of plain blue.
- Home and Movies/Series headers use the same poster lettering and one-line facts.
- Continue watching now always appears at the top of Home, even when it loads after the catalogues.
- Bundles the Anton font (SIL Open Font License, see licenses/).


## 0.9.1 (polish)

**Changed**
- Home: the artwork now fades smoothly into the page with no visible edge, and cards no longer grow
  and shrink as you move along a row.
- Movies and Series use the same design as Home: big header with artwork and details, smaller cards,
  smooth scrolling, and hold OK on a card to change that row's size or shape.
- New player controls: title, clock and end time at the top; round play/pause and 10-second skip
  buttons; Audio and Subtitles show what's playing now (e.g. "English, 5.1").
- English is now the preferred audio and subtitle language (unless you'd picked one), and English
  tracks are listed first.
- Starting a film or episode shows an animated Zapp logo over the title's artwork, from choosing play
  (and while your debrid service fetches it) until the picture appears.


## 0.9.0 (new Home)

**New**
- Home is now just your films and series: live TV rows are gone from it (Live TV and the guide are in the
  sidebar as before).
- A big header shows whatever you're resting on: artwork across the top of the screen, logo or title,
  year, rating, runtime, genres, description and cast. It changes after a short pause so fast scrolling
  stays smooth.
- Continue watching is always the first row, with landscape cards and how much is left.
- Smaller cards, and smoother scrolling: the row you're on glides to the top and the card you're on stays
  in the same place as you move along.
- Hold OK on any card to change its row: Small, Medium or Large cards, posters or landscape, move the row
  up or down, or hide it. In Continue watching you can also remove that title.
- Sources: "Ready to play only" (Settings, Playback) hides sources that would have to download first.
  Zapp asks Premiumize and TorBox which torrents they already have, and reads the ready markers add-ons
  put in source names. Ready sources get a "Ready" tag.
- "Best quality first" and "Highest quality" (Any, up to 1080p, up to 720p) for choosing sources.
- Autoplay is on: films and episodes start the best source straight away. "Let me choose" still shows
  the list, and you can turn it off in Settings.


## 0.8.1 (Nuvio import)

**New**
- Import add-ons from Nuvio (Settings, Accounts and sync). Zapp reads the add-on list from Nuvio TV's own
  "Manage from phone" page while it's open (on this TV, or another device by address) and installs them
  with their settings. Watch history, progress and library come across through Simkl.

## 0.8.0 (debrid services)

**New**
- Debrid services (Settings, Accounts and sync): Real-Debrid and AllDebrid sign in with a code or QR on your
  phone; Premiumize and TorBox take your API key on the phone page (new Debrid tab). Keys and tokens are
  stored encrypted.
- Torrent sources from your add-ons now play: Zapp sends the torrent to your debrid service, picks the
  right file (by name, position, or the biggest video) and plays the link it returns. With several
  services connected they're tried in order. The source list shows "Through Real-Debrid" (etc.).
- Clear messages when a service doesn't have something ready yet, needs premium, or has signed Zapp out.

**Note**
- Many add-ons can use your debrid account themselves when you configure them with it; their sources
  then play directly without this step.

## 0.7.0 (Simkl sync)

**New**
- Simkl sync (Settings, Accounts and sync). Sign in by scanning a QR code and approving on your phone;
  Zapp never sees your password. Uses Simkl's current sign-in (AUTH V2).
- Brings in your Simkl watched history (films and episodes), paused progress (Continue watching)
  and Plan to Watch / Watching lists (Library). Checks for changes when Zapp starts and every 30 minutes,
  and only downloads what changed.
- Sends what you watch in Zapp back to Simkl as it happens (start, pause, stop; 80 % or more counts as
  watched). Adding to your Library also adds to your Simkl Plan to Watch list.
- With Nuvio set to use Simkl for watch progress and library, the two apps stay in step.
- The Simkl app ID can be pasted on the phone page (new Simkl tab), or built in from a SIMKL_CLIENT_ID secret.
- Progress synced from Simkl resumes at the right point even before Zapp knows the film's length.

**Changed**
- Database version 7 (progress can be stored as a percentage). Upgrades keep all data.

**Limits**
- Removing something from your Library isn't sent to Simkl yet.
- Titles need an IMDb id (as Cinemeta and most add-ons use) to sync.

## 0.6.0 (Stage 4: Stremio add-ons)

**New**
- Stremio add-on support. Install add-ons from your phone (QR page, Add-on tab) or by typing a link;
  turn them on or off, reorder and remove them in Settings, Add-ons. One-tap suggestion: Cinemeta.
- Movies and Series in the sidebar: a hero with the focused title's artwork and a row per catalogue,
  loading more as you scroll.
- Detail pages with artwork, logo, year, rating, runtime, genres, description, cast and director;
  Play or Resume, Start over, Choose source, Add to library; seasons and episodes for series.
- Source picker: asks every add-on at once and shows quality, size, provider and tags (HDR, Dolby Vision,
  HEVC, Atmos, Remux). Optional autoplay of the first suitable source (Settings, Playback).
- Film and episode player: Left/Right seek (hold to go faster), controls, audio, subtitles, stream info,
  switch source mid-film keeping your place, progress saved as you watch, next-episode countdown.
- Library screen; Continue watching for films and series on Home (hold OK to remove a card).
- Settings, Home screen: show, hide and reorder Home rows, including add-on catalogues.
- Search includes films and series from add-ons.
- Returning from a title or the player puts you back on the card you opened.

**Changed**
- Database version 6 (adds add-ons, watch progress and library). Upgrades keep all data.
- Add-on install links are stored encrypted, as they can contain your add-on settings.

**Not yet**
- Torrent-only sources need a debrid service (next), and Nuvio plugins (later).
- Simkl sync with Nuvio (next).

## 0.5.1 (crash fix from crash report)

**Fixed**
- App closing when moving between lists with the remote ("Release should only be called once" in
  Compose's focus restorer, a known bug of the Compose version used). Zapp no longer uses that feature;
  it remembers the focused item itself, so returning to a list still lands where you were.
- Moving into the sidebar now always lands on the screen you're on.

## 0.5.0 (Stage 3: player)

**New**
- Player controls: press OK while watching for a controls bar with Play/Pause, Channels, Audio,
  Subtitles, Stream info and Favourite. It hides after a few seconds without key presses.
- Audio track choice (language, codec, stereo or 5.1) and subtitle choice, including Off.
- Subtitles are drawn by the app: size, style (white with shadow, white on a dark box, yellow)
  and position are set in Settings, Subtitles, with a live preview. Picture-based DVB subtitles are shown too.
- Stream info: resolution, frame rate, video and audio codec, bitrate, buffer and dropped frames.
- Seek bar with rewind and fast-forward (Left/Right, hold to go faster) for streams that allow seeking,
  such as catch-up or HLS streams with a rewind window.
- If a channel fails, the controls open with Try again and Next channel.
- Settings, Playback: preferred audio language and an optional bigger buffer for unsteady connections.
- DASH streams are supported in addition to HLS and MPEG-TS.

**Changed**
- In the player, OK now opens the controls; the channel list is on Left (and in the controls).

**Not yet (needs movies and series from Stage 4)**
- Resume playback, Continue watching for films and episodes, and next-episode autoplay.

## 0.4.1 (crash fix)

**Fixed**
- Likely cause of the app closing while the TV guide updates and you scroll categories or channels:
  guide downloads now go into a separate staging table and are swapped in at the end, so open
  channel lists reload once instead of every few seconds. Channel rows also stay the same on-screen
  element while they reload, so the item under the remote is never removed.
- Home rows use unique keys even when an M3U playlist lists the same stream twice.

**New**
- Crash reports: if Zapp closes unexpectedly, the error is saved (with logins removed). Settings,
  Updates and about shows it with a QR code that opens the full report on your phone to copy.

**Changed**
- Database version 5 (adds the staging table and clears leftovers of the old guide method).

## 0.4.0 (Stage 2: Live TV and guide)

**New**
- Search in the sidebar: finds channels across all playlists (current playlist first) and programmes in the
  TV guide. OK on a programme that's on now plays its channel; upcoming ones tell you when they start.
- Guide filter: All channels or On now only (remembered).
- Update guide button and "last updated" time on the guide screen.
- Clear guide messages: no guide link, not downloaded yet, downloading, or nothing matching.
- Programme artwork from the guide (XMLTV `<icon>`) in the guide info panel, Live TV preview,
  Home hero and the player's info bar.
- Settings, Sources: each playlist has a Guide link button to add or change its XMLTV link.

**Fixed**
- Guide channel ids are now matched without regard to upper/lower case, so more channels get programmes.

**Changed**
- Database version 4 (adds programme artwork). Upgrades keep all data.

## 0.3.0 (Stage 1: foundation and navigation)

**New**
- Collapsible sidebar (Home, Live TV, TV guide, Settings). It opens with labels when the remote moves onto it.
  Back from any screen jumps to the sidebar; Back twice on the sidebar exits.
- Home screen with a hero that previews the channel you rest on, plus rows for
  Continue watching, Favourites and On now. Returns to the card you were on after watching.
- Recently watched channels (counted after 10 seconds of viewing), shown on Home and as a category in Live TV.
- Settings reorganised into Sources, Live TV and guide, and Updates and about.
- Guide auto-update interval is now adjustable: off, 6, 12 or 24 hours (checked while the app is open).
- Every successful build is published as a GitHub release, so the newest APK is always at
  `github.com/jsbccy7mks-art/Eureka/releases/latest/download/zapp-tv.apk`.

- Built-in updater (Settings, Updates and about): checks GitHub for a newer build, downloads it and opens
  the installer. It also checks quietly every six hours and marks Settings with a dot when an update is ready.
- Builds are now release builds (faster on TV hardware than the old debug builds) and the build number
  becomes the app's version code.

**Security**
- Playlist logins and links are encrypted with a key in the Android Keystore.
- Xtream channel links no longer store your username and password; the full link is built only when playing.
- Existing data from 0.2 is upgraded automatically on first start (nothing to re-add).

**Changed**
- The top tab bar is replaced by the sidebar. Playlists moved to Settings, Sources.
- Database version 3 (adds recently watched). Upgrades from 0.1 and 0.2 keep playlists and favourites.

**Known limitations**
- M3U channel links are stored as the playlist provides them; if your provider puts a login inside
  each M3U link, those links still contain it.
- The player library may write a stream link into the device's system log when a stream fails to play.

## 0.2.0
- New look, phone setup by QR code, TV guide grid, favourites, preview window, in-player channel list.

## 0.1.0
- Xtream and M3U playlists, channel browser and fullscreen player.
