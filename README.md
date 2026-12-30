# ShelfLink

An open source ebook reader for Android. Paste the address of any online library and start reading.

## Libraries

- Adds a library by its address. If it has an OPDS catalog, ShelfLink shows its books itself.
- Opens every other site in the in-app browser. EPUB and PDF files you download there go to your shelf.
- Opens locked books in the library's own web reader, if it has one.
- Searches one library or all of them, and keeps pages you've seen for when you're offline.
- Signs in to private catalogs. The password is kept encrypted on your phone.

## Reading

- EPUB and PDF, with contents, bookmarks, highlights, notes, search and read aloud
- Seven page themes, eight fonts, and control over size, spacing, margins and alignment
- Turning pages or scrolling, by tap, swipe or volume buttons
- A way back after every jump, reading statistics and a daily goal
- A dictionary for selected words, from Wiktionary, and translation through MyMemory. Only the words you look up or translate are sent, and only when you ask.

## Your shelf

- Wooden shelves in natural brown or black, or a plain background
- Grid, cover and list layouts, series, sorting, filters, favourites and collections
- One backup file with your books, places, notes, collections and libraries, saved by hand or automatically in a folder you choose
- In English and Turkish
- No account, no ads and no tracking

ShelfLink doesn't remove copy protection (DRM) from books.

## Building

GitHub builds the app on every push; the APK is attached to each run under **Actions**.
To build it yourself, use JDK 21, the Android SDK and Gradle 9.7:

    gradle :app:assembleDebug

## License

ShelfLink is free software under the [GNU GPL v3](LICENSE).
Third-party components are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
