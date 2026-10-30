# Put Aks in its own GitHub repository

Recommended repository name: `aks-journal` (Private). The connected GitHub actions available in this ChatGPT session can manage commits, branches, files and workflow artifacts in an existing repository, but they do not expose GitHub's **Create repository** operation. The repository has to be created once by its owner.

1. Open [GitHub's new repository page](https://github.com/new?name=aks-journal&visibility=private).
2. Name it `aks-journal`, choose **Private**, and tick **Add a README file** so the `main` branch exists. Do not add a licence or gitignore.
3. The repository owner can then upload this source project, or provide the exact `owner/aks-journal` repository name so the remaining GitHub setup can be applied there.

To upload from a local machine, clone the new repository first, then copy the contents of this `AksJournal` folder into the clone:

```bash
git clone https://github.com/<your-account>/aks-journal.git
cd aks-journal
# Copy the contents of the AksJournal project folder into this folder.
git add .
git commit -m "Add Aks local-first Android journal"
git push
```

In repository **Settings → Security**, enable **Dependency graph** and **Dependabot alerts/security updates**. A push to `main` triggers the Aks Android APK workflow. It submits the resolved Gradle dependency graph, runs source checks and Android Lint, builds a debug APK, verifies its signature, and uploads the `aks-moto-g54-debug-apk` artifact. Download it from the successful Actions run's **Artifacts** section.

Keep the repository private while evaluating the app. Do not commit real journal entries, exported backups, signing keystores, passwords or personal data.
