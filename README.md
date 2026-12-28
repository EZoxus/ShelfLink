# ShelfLink

An open source ebook reader for Android. The goal: paste the address of any online library
and start reading.

**Status: early development.** Opening EPUB and PDF files comes first. Library catalogs and
the in-app browser are next.

## What it does

- Opens EPUB and PDF files and keeps its own copy on your shelf
- Remembers your place in every book
- Table of contents and bookmarks
- Text size and light, dark and sepia themes for EPUB books

## Planned

- Add an online library by its address (OPDS catalogs)
- An in-app browser for libraries without a catalog
- Reading locked loans in the library's own web reader

ShelfLink doesn't remove copy protection (DRM) from books.

## Building

GitHub builds the app on every push; the APK is attached to each run under **Actions**.
To build it yourself, use JDK 21, the Android SDK and Gradle 9.7:

    gradle :app:assembleDebug

## License

ShelfLink is free software under the [GNU GPL v3](LICENSE).
Third-party components are listed in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
