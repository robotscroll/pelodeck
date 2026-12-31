# Teach on PeloDeck

Riders can choose **Class Select → Instructors** during a ride, read about your classes and play videos in the built-in YouTube browser. You keep publishing on your own channel. No passwords, API keys or APK builds are needed to submit a profile.

## Submit a profile

1. Fork this repository and create a branch. Find your [YouTube channel ID](https://www.youtube.com/account_advanced). Use the permanent channel link with the ID beginning with UC, even if your usual link uses an @handle.
2. Add one object to [catalog.json](catalog.json) inside the existing square brackets. Separate objects with commas. Replace all example details below. Use plain, single-line text for your name (60 characters), welcome (200) and class description (320). Include class language, level and gear. Remove introVideos or use an empty array if you prefer. Include at most two public YouTube watch links without tracking parameters.
3. Upload a **1280 × 720 JPEG** up to 512,000 bytes as `instructors/covers/YOUR_CHANNEL_ID.jpg`. Match capitalization exactly. Remove EXIF and private information before uploading. Only submit work you have permission to distribute publicly.
4. Open a pull request against main titled **Instructor – your channel name**. Copy the [instructor checklist](../.github/PULL_REQUEST_TEMPLATE/instructor.md) into the description. Provide a public way to confirm you represent the channel, such as linking your PR in a channel post. Never post credentials or private contact details. Change only your entry and image.
5. Check the automated results and address review comments. To update or withdraw, submit another PR editing or deleting the entry and cover. Previous versions may remain in Git history.

Example object with fictional IDs

```json
{
  "name": "Studio Sunrise",
  "channel": "https://www.youtube.com/channel/UCaaaaaaaaaaaaaaaaaaaaaa",
  "welcome": "Hi, I’m Sam. Come ride with me at your own pace.",
  "classes": "Beginner-friendly rides in English, from 15-minute intervals to 45-minute climbs. Bring water and a towel.",
  "introVideos": [
    "https://www.youtube.com/watch?v=abcdefghijk",
    "https://www.youtube.com/watch?v=12345678901"
  ]
}
```

## Review and delivery

Run `python -I instructors/validate.py` with Python 3 and Pillow installed. The check validates format, duplicate channels, image dimensions and file size. Maintainers must review the diff, confirm ownership and image permissions, check that the links work and belong to the channel, and review suitability for riders. Decline submissions with unrelated changes. Only merge approved submissions.

Compatible app versions fetch the public catalog and covers from GitHub when riders browse instructors. Opening a profile loads up to 15 recent uploads from the [YouTube Atom feed](https://developers.google.com/youtube/data/guides/push_notifications). Uploads may include non-class videos. The channel button works independently of the feed. Playback remains on YouTube and uses the shared browser session. GitHub and YouTube receive normal network requests. No rider profile details are added to those requests.

Allow time for GitHub and image caches to refresh after a merge. Reopen the directory to refresh. Installed versions without the Instructors tab need an app update first.
