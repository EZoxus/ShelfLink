# Test signing key

`test.keystore` signs **test builds only**. It is public on purpose, so that every GitHub
build has the same signature and can be installed over the previous one.

Because anyone can use it, never sign a real release with it. Releases need a private key
that is kept out of this repository.
