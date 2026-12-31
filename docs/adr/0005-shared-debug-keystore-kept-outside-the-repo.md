# One debug keystore, kept outside the repo, signs both apps

The Ride Hub signs in to YouTube through an Android OAuth client, which Google matches to the app by package name and signing-key SHA-1. With no signing config, every CI run signed the debug APKs with a fresh random key, so a CI-built Ride Hub couldn't sign in, and installing one CI build over another failed with a signature mismatch. Both apps' debug builds now sign with one keystore at `~/.config/spincyclecast/debug.keystore`, with the standard Android debug passwords. CI writes the same file there from the repository secret `DEBUG_KEYSTORE_BASE64`. So CI and local builds share one SHA-1, registered once in the Google Cloud project. The repo is public, so the key is not in it.

## Considered Options

- **Keystore committed to the repo:** nothing to set up on a new machine, but anyone could sign an APK as `com.spincyclecast.hub` that installs over the rider's, taking its data and YouTube access with it.
- **Making the repo private to commit it:** loses branch protection on `main` on the free plan.
- **No shared key; build locally and register each machine's own debug key:** no setup, but CI APKs never sign in, and each new machine means another SHA-1 in the console.

## Consequences

- The file is the secret (its passwords are public knowledge). Whoever holds the repo's secrets or the rider's PC holds the key.
- A new machine needs the file copied to it, and the rider keeps a backup: a GitHub secret can't be read back.
- A build without the file still works, signed with the machine's own debug key and a warning; it can't sign in to YouTube. Pull requests from forks and Dependabot get no secrets and build this way. A push to `main` without the secret fails CI.
- Apps installed before the change were signed with other keys and have to be uninstalled once, which takes the Ride Hub's history with it: back up first, restore after (`docs/setup.md`, "If the signing key changes").
- Changing the key later means registering a new SHA-1 and another uninstall, so the key stays put.
- A release build, if there ever is one, needs its own key; this decision covers debug builds only.
