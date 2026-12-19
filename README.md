# Review Plus

Review Plus adds file-level comments to GitHub pull request reviews in JetBrains IDEs. Start a discussion about the whole file from the pull request's file tree, then read and reply to file discussions in the IDE.

| Comment on a file | Read the discussion in the editor |
| :---: | :---: |
| <img src="docs/comment-on-file.png" alt="The Comment on File action in the GitHub pull request file tree" width="360"> | <img src="docs/editor-discussion.png" alt="Two pending file comments shown in the editor" width="535"> |

File discussions also appear above the pull request diff.

![Pending file comments above the diff, with a comment count next to the file in the pull request tree](docs/pull-request-diff.png)

## Installation

### JetBrains Marketplace

Install [Review Plus](https://plugins.jetbrains.com/plugin/37522-review-plus) from JetBrains Marketplace or search for **Review Plus** under **Settings → Plugins → Marketplace** in your IDE.

### Build from source

Use JDK 25 or later and run the Gradle wrapper from the repository root.

```bash
./gradlew buildPlugin
```

The build looks for the IDE in `/usr/share/idea` by default. To use another installation, pass `-PideHome=/path/to/ide` or set the `IDE_HOME` environment variable. The IDE installation must include the Git and GitHub plugins.

### Install from a ZIP

1. In your IDE, open **Settings → Plugins**, open the gear menu, and choose **Install Plugin from Disk**.
2. Select the plugin ZIP from `build/distributions/` and restart the IDE if prompted.

Review Plus targets JetBrains IDE builds `263.8311` through `263.*`.

## Usage

1. Open a GitHub pull request in your IDE and show the changes for **All commits**.
2. Right-click a file in the pull request's file tree and choose **Comment on File…**.
3. Enter your comment and click **Add to Review** to save it to your pending GitHub review.
4. Open the file's diff to read or reply to its discussions. Submit the pull request review when you're ready to publish your drafts.

## License

Review Plus is licensed under the [GNU General Public License](LICENSE), version 3 or, at your option, any later version (`GPL-3.0-or-later`).
