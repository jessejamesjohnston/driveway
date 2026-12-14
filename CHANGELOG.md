# Changelog

What changed in each version of Driveway, for people who use it. The format follows
[Keep a Changelog](https://keepachangelog.com/en/1.1.0/); versions follow the app's own numbering.
Versions before 0.3.0 were private test builds, were not published and are not listed.

## [0.3.3] - 2026-12-14

Version 0.3.3.

### Changed
- On a tablet, an unfolded foldable or a laptop, the home screen now sits in a centered column as
  wide as Add a server and Settings, instead of spreading across a wide window. At 100% and 115%
  text the server cards still sit in two columns, with **Add a server** and **Open Files** after
  the list. At 130% text and above, the cards take one column at any window width, and Add a
  server and Open Files move to the bar pinned at the bottom of the screen, as on a phone. Before,
  a wide window kept two columns and the buttons after the list at every text size.
- With no servers yet, the title and the sentence under the house are centered under it.
- On Add a server, "Step 1 of 3" and the line under it start on the same edge as the section
  labels.
- An S3 server's folders open faster: Driveway no longer asks the server about each file before
  Files can show the folder. The date shown for an S3 file is when the server stored it, so a
  rename or a move shows the time of that rename or move. An S3 server with `no_head_object`,
  `decompress`, `download_url` or an Object Lock setting lists as before, with each file's own
  time.
- Open Settings on the Permissions card, once notifications were refused for good, opens
  Driveway's notification settings, as the note under Check for updates does. Before, it opened
  App info, one step short of the switch.
- The notices for a server that couldn't be removed, for a device with no Files app, and for a
  missing browser or email app say **Close**, like Driveway's other notices, instead of OK.
- With Nearby devices off, an OpenStack Swift server whose sign-in address is on your local
  network now gets the Nearby devices message. Before, it said to check the server's address
  and port.
- A Files.com server that can't be reached now gets the messages a server with a typed address
  gets: a site name that can't be looked up says to check its spelling, and other network errors
  say to check its address. Before, both said to check the internet connection.
- With a keyboard, focus on a filled button (Add a server, Connect, Save) is easy to see: a line
  in the page color runs inside the focus ring. Before, the ring was the same green as the button.
- One press of Escape closes the sentence that explains a permission before Android asks (it
  took two). Nothing is asked or remembered, and the next Add a server starts its questions over.
- In Settings, after Not now, or Don't allow on Android's question, for the weekly check's
  notification, keyboard focus goes to the note's **Allow notifications** (or **Open Settings**)
  instead of the top of the page. After Allow it goes to the weekly switch. Coming back to the
  window keeps focus where it was.
- On the Permissions card, after Android answers, keyboard focus stays on that row's button, or
  moves to the next one in the card, instead of jumping to Back.

### Fixed
- In Settings, the message bar now closes on time after keyboard focus has passed through its
  Close button. Before, it stayed up until you closed it.
- With Turkish or Azerbaijani as the device's language, a file whose extension has an I in it,
  such as SCAN.TIFF, now gets its type. Before, the I was lowercased the Turkish way and the file
  got no type.
- **Sign in again** counts for one attempt only. Choosing it while a key or a picked file was still
  on its way, or while the form refused a setting, no longer makes the next plain Test connection
  or Save sign in again unasked.
- When the form refuses a setting under a folded More settings, the section now unfolds, so you
  see the setting and the reason. Before, Connect seemed to do nothing.
- With a second Add a server screen opened over the first and then closed, a key made or a file
  picked on the first now reaches it. Before, it was dropped and Connect stayed off.
- A key made with Create a key that has no form to go to (its form was closed, or a check of the
  form was running) is dropped instead of kept in memory with its private half. If that happens,
  press Create a key again.

## [0.3.2] - 2026-12-04

Version 0.3.2.

### Changed
- Settings, About: **Check for updates** and **Check weekly** are now one row, as in the other
  Merriment Labs apps. Select the row to check now; the switch at its end turns the weekly check
  on or off (still off until you turn it on; if you had it on, it stays on). The line under the
  row says what each part does.
- The switch is the Material 3 switch the other Merriment Labs apps use, in Driveway's colors,
  lined up with the icons in the rows around it.
- The answer to a check appears in a message bar at the bottom of Settings instead of under the
  row. When a newer version is out, the bar says so and **View release** opens its page in your
  browser; the page no longer opens by itself. The bar stays up 6 seconds, or 10 when it has View release
  (longer if you asked Android for more time to act), and waits while you're on its buttons.
- Turning on the weekly check explains the notification in a sentence under the row, with Not now
  and Continue, before Android asks. Whenever the switch is on but a notification can't be shown
  (you chose Not now or Don't allow, or turned Driveway's notifications off later), a note under the row says
  a new version won't be announced, with **Allow notifications** while Android would still ask and
  **Open Settings** once it won't.
- The weekly check asks GitHub nothing in a week when Driveway couldn't show a notification. The
  check follows no redirect and reads a smaller, time-limited answer.
- The weekly check now stays scheduled across a restart of your device, so it keeps working if
  you use Driveway only through Files. This adds Android's "run at startup" permission
  (RECEIVE_BOOT_COMPLETED); nothing is scheduled while the weekly switch is off.
- In right-to-left languages, the open-in-browser icons point the reading direction, as the
  chevrons already did.
- With the keyboard, the message bar's buttons (View release, then Close) are the next stops after
  Check for updates. The bar never takes focus by itself, and closing it from the keyboard puts
  focus back on Check for updates.
- After an update is installed, the weekly check is rescheduled right away, not only when you
  next open Driveway.
- Driveway now tells a permission refused for good from one Android would still ask about by
  Android's own answer. If you dismissed the first question, refused it once, or allowed
  notifications and later turned them off, the button asks again instead of sending you to
  Settings.

## [0.3.1] - 2026-11-28

Version 0.3.1.

### Changed
- Before Android asks for a permission, Driveway now says in one sentence what it's for and what
  happens without it, with Not now and Continue: Nearby devices and notifications when you first
  add a server (one at a time), Nearby devices when you tap Look for servers, notifications when
  you turn on Check weekly. It never asks at launch. Not now is remembered for that use only, so
  another use still says why first (adding a server and Look for servers count as one use: both
  are about reaching servers on your network). Once a permission was refused for good, its button
  says **Open Settings**.
- On a Googlebook, Driveway's window opens at 1040 by 700, wide enough for the
  two-column form, and its title bar follows the light or dark theme.
- Settings, About: the icons match the other Merriment Labs apps, and a line says that Android's
  backup doesn't copy your servers or their sign-ins.
- The button and menu item for changing a saved server say **Edit**, and the screen they open is
  called Edit server. Messages that send you there say "choose Edit".
- Links in About and a service's sign-in page open in an in-app browser tab on phones, foldables
  and tablets, and in your browser as a normal tab on a Googlebook. Without an app
  that offers in-app tabs, they open in your browser. The update notification opens your browser,
  so it still works if the browser it would have used is uninstalled before you tap it.
- On a phone, **Add a server** and **Open Files** stay at the bottom of the home screen, above the
  system bar, however many servers you have; the list scrolls above them. Add a server is at the
  start of that bar and Open Files at its end. On a tablet, a laptop or an unfolded foldable they
  stay after the list, as before.
- On a phone, when connecting to a server fails, **Save anyway** sits at the end of the bottom bar,
  with **Back to details** at the start, as on the home screen.

### Fixed
- A server name that can't be looked up (misspelled, or one that doesn't exist) now says so: no
  address is known for it, so check the spelling or type the server's address instead. Before,
  with Nearby devices off, it blamed that permission. The Nearby devices message now appears only
  when that permission is what stands in the way: a .local name, or a server on your local
  network.
- An SFTP server saved with Save anyway before Driveway was ever shown its key now says on its
  card that Driveway hasn't connected to it yet, with Connect. Before, it said its identity needed
  checking, though there was nothing to check yet.
- With neither a password nor a key, Connect now says "Enter a password, or make a key" in red
  under the Password field, read out by a screen reader, and the message goes as soon as you type
  a password or make a key. Before, it was small gray text above Connect that stayed.
- A field that takes focus, as when Enter moves you from Server to User name, now comes fully into
  view above the on-screen keyboard.
- In Settings, About, the rows that open a web page or your email app say so to a screen reader
  ("opens in browser", "opens email"), as in the other Merriment Labs apps.
- On a form with two columns (a tablet in landscape, a laptop), Enter or Next in a field now goes
  to the next field in reading order, down the first column and then the second. Before, it went
  to the nearest field below, so on the SFTP form Server skipped User name and went to Password.
- A save that failed because the device was out of space now also shows on the server's card,
  with Dismiss, until you dismiss it or save the file again. Before, it showed only as a
  notification, so with notifications off it showed nowhere.
- When a field can't be used, the reason now appears in red directly under that field, the moment
  you leave it or press Connect or Save, and the field is outlined in red. Before, the reason went
  to one line at the end of the form, which on a laptop window or above a phone's keyboard was
  usually out of sight, so only the outline showed. The field and its reason scroll into view if
  needed, without moving you from the field you're in, and a screen reader reads the reason once.
  With the on-screen keyboard up (a tablet in landscape, say), the whole reason is brought above
  the keyboard, not only its first lines.
- The server kinds on Add a server (SFTP, SMB, NFS, WebDAV) and the server cards on the home
  screen are the same height as the others in their row, so a card with fewer words no longer
  ends short of the one beside it.
- A few rare characters that only look like a colon or a slash (`ꓽ`, `᛬` and `╱`) are now
  pointed out in an address's server part, like the full-width ones. A folder may still be named
  with them, wherever it is in the address.
- A folder whose name holds a character that only looks like `:`, `/`, `?` or `#` (such as
  `写真：2024`, `なぜ？`, `第＃1`, `上／下`, `why⁉`, Armenian `։` or Hebrew `׃`) is now accepted in an
  address that also holds an `@`: a Nextcloud address with an email user name, or a user name
  typed before the server. Such a character is still pointed out in the server part. A character
  that only looks like `@` (a full-width `＠`) is still pointed out anywhere, a folder's name
  included, because a log can't tell it from a real one: for a folder named with it, type it
  percent-encoded (`%EF%BC%A0`, as in `メモ%EF%BC%A02024`), which is accepted, or set the address to
  the folder that holds it.
- When the Server field holds something other than a server's name (a user name and password
  before an @, a folder, a port that isn't a number), the message says what to take out without
  repeating what you typed, so a password typed there is never shown back or read aloud.
- A user name and password typed after a `/`, `?` or `#`, as in `https://CORP/alice:password@nas`,
  are pointed out, with a message that says to put them in User name and Password (or, where the
  sign-in stays in the address, to write the `/` as `%2F`). Such an address was read as the
  server `CORP` and a folder, so the password was kept in the address and sent to `CORP` in the
  request. If you meant a login, put the user name and password in their own fields. If you meant
  a folder, write its `@` as `%40` (or set the address to the folder above it); these folder names
  are now pointed out too:
  - a first folder with a `:` and an `@` in it, such as `notes:2024@home`;
  - a first folder with a `:` followed by a folder with an `@`, such as `12:30/team@home` or
    `16:9/x/bob@example.org`;
  - a first folder that looks like an IPv6 address, a drive letter or an email address with a
    prefix, followed by an `@`, such as `fe80::1/x@y`, `C:/Users/alice@corp`,
    `mailto:alice@example.com` or `shared:alice@example.com`;
  - a query holding a `:` and an `@`, such as `?ts=2024-01-01T12:30:00&owner=alice@example.com`;
  - a first folder with a full-width or script colon and an `@` in the same folder, such as
    `写真：2024@home`.

  A first folder with a full-width colon and an `@` only in a later folder
  (`写真：2024/alice@example.com`), and a colon and an `@` deeper in the path, stay accepted.
- A Koofr server's Address must be a whole address starting with https:// (or http://). One Driveway
  can't read, such as `::` or one with a line break in it, closed the app on Connect; one without
  https://, such as `nas.example/Photos`, never connected. Both are now pointed out on the form,
  on the Address field.

## [0.3.0] - 2026-11-25

The first public release.

### Added
- Settings, About: **Check for updates** asks GitHub for the latest release and opens its page
  when there is a newer one. **Check weekly**, off until you turn it on, does the same about once
  a week and tells you in a notification. Nothing about you or your device is sent, and Driveway
  never downloads or installs anything itself.
- About now lists Merriment Labs, the source code and the license, in the same order as the other
  Merriment Labs apps.

### Changed
- The SFTP form's Server hint matches the other forms ("nas.local or 192.168.1.10").
- A server that can't sign in again offers Remove on its card.
- The Server field of SFTP, SMB, NFS and FTP accepts a port after the name, like
  `nas.local:2222` or `[2001:db8::1]:2222`: as soon as you leave the field, the port moves to
  Port under More settings, and wins over a different one already there (the form says so). A
  port that isn't a number from 1 to 65535, a folder, a user name, or another kind of server's
  address (`https://...`) is pointed out on the form instead of failing as "can't reach".
- An address in a server's settings (WebDAV's Address, a service's endpoint or host) is checked
  by the engine's own address check, the one the form uses as you leave the field and when you
  connect or save. A user name and password typed in WebDAV's Address
  (`https://you:password@host/dav`) move to User name and Password when those are empty; when
  they already hold a login, that one is used and the address's copy is taken out. The form says
  which. An address Driveway can't use, such as one without `https://`, with a stray `%`, or
  with a password that holds a space or a quote, is pointed out on its field, without repeating
  it, instead of failing as "can't reach". So is one that reads two ways, like a password with a
  `/` in it typed after the user name, which looks like a server, a port and a folder with an
  `@`: the form says to type the login in User name and Password, or to write an `@` in a
  folder's name as `%40`. So is one with a character that only looks like `@` (a full-width
  `＠`), or like `:`, `/`, `?`, `#` or a dot in the server's name, or like `:`, `/`, `?` or `#`
  in a folder when the address also holds an `@`: the form says to set the address to the folder
  that holds that folder and open it in Files, or to retype the character. International server
  names, and folder names in any script, including the full-width `：`, `？`, `＃` and `／` that
  Chinese and Japanese names use, are accepted as typed. A saved server whose address can't be
  used says so on its card and in Files, naming the setting to change.
- An error says what happened and what to do next, in Driveway's own words, on a server's card,
  in Files and in a failed save's notification. The technical detail from the server or the
  network goes only to the app's log, with passwords, API keys, private keys and sign-in tokens
  found by their shape and taken out, and each entry cut to 8,000 characters. A
  server that can't be reached names what to check: its address and port when you typed one, the
  internet connection for a service such as Dropbox. A sign-in a service refuses shows what the
  service said, labeled as the service's.
