# YouTube Data API v3: what it allows for building a ride queue

Research for [#5](https://github.com/chrisparsons83/spincyclecast/issues/5), part of map [#1](https://github.com/chrisparsons83/spincyclecast/issues/1).
Sources checked 2026-12-02. Every claim cites the first-party Google page it came from.

## Question

From an Android app, using the rider's own OAuth, can we:

- list subscriptions and their recent uploads
- list the rider's playlists, including Watch Later and Liked
- run searches
- get video durations so a queue can be sized?

Is the personalised home feed exposed? What does each operation cost in quota, what is the default daily quota, and does a personal-use app need verification?

## Answer in brief

| Queue source | Feasible? | How |
|---|---|---|
| Subscriptions → recent uploads | **Yes** | `subscriptions.list?mine=true` → `channels.list` (`contentDetails.relatedPlaylists.uploads`) → `playlistItems.list` on each uploads playlist |
| Rider's own playlists | **Yes** | `playlists.list?mine=true` → `playlistItems.list` |
| Liked videos | **Yes** | `channels.list?mine=true` gives the `likes` playlist ID, or use `videos.list?myRating=like` |
| Watch Later | **No** | The API blocks it: the ID can't be retrieved, and listing its items returns 403 `watchLaterNotAccessible` |
| Search | **Yes, but capped** | `search.list`: 100 calls/day in its own quota bucket (since June 2026) |
| Durations | **Yes** | `videos.list?part=contentDetails&id=…` (up to 50 IDs per call) returns an ISO 8601 `duration` |
| Personalised home feed | **No** | `activities.list?home=true` is deprecated and returns an empty response. Nothing replaces it. |

Quota is not a constraint for one rider. Verification is not needed if the OAuth project is created in **Personal mode**.

## Details

### Subscriptions and their recent uploads

- `subscriptions.list` with `mine=true` returns the authenticated user's subscriptions. `maxResults` goes up to 50 (default 5), so page with `nextPageToken`. `order` can be `alphabetical`, `relevance` (the default) or `unread` ("Sort by order of activity"). Each call costs 1 unit. [subscriptions.list](https://developers.google.com/youtube/v3/docs/subscriptions/list)
- Every channel has an uploads playlist: `contentDetails.relatedPlaylists.uploads` is "The ID of the playlist that contains the channel's uploaded videos." [channels resource](https://developers.google.com/youtube/v3/docs/channels)
- Read that playlist with `playlistItems.list` (1 unit, `maxResults` up to 50). The response has no duration. [playlistItems.list](https://developers.google.com/youtube/v3/docs/playlistItems/list)
- **Don't use search to find recent uploads.** The `search.list` docs say: "To reliably retrieve a channel's most recently uploaded videos, do not use `search.list`." Its `order=date` results come from the search index and can be delayed or incomplete. [search.list](https://developers.google.com/youtube/v3/docs/search/list)
- Another option is `activities.list` with `channelId`, which returns that channel's activities. Requests that use `channelId` don't need OAuth. [activities.list](https://developers.google.com/youtube/v3/docs/activities/list)

### Playlists, Liked videos and Watch Later

- `playlists.list` with `mine=true` returns "playlists owned by the authenticated user" (1 unit, `maxResults` up to 50). [playlists.list](https://developers.google.com/youtube/v3/docs/playlists/list)
- **Liked:** `relatedPlaylists.likes` is "The ID of the playlist that contains the channel's liked videos." [channels resource](https://developers.google.com/youtube/v3/docs/channels) `videos.list` with `myRating=like` also "Returns videos rated `like` … by the authenticated user." [videos.list](https://developers.google.com/youtube/v3/docs/videos/list)
- **Favorites:** deprecated. The ID may point to an empty playlist that can't be fetched. [channels resource](https://developers.google.com/youtube/v3/docs/channels)
- **Watch Later and watch history are unavailable:**
  - Since 15 September 2016, "the watch history and watch later playlist IDs cannot be retrieved using the API". The `watchHistory` and `watchLater` properties now return `HL` and `WL` for every channel. [Revision history](https://developers.google.com/youtube/v3/revision_history)
  - `playlistItems.list`: "Items in 'watch later' playlists cannot be retrieved through the API" (403 `watchLaterNotAccessible`). [playlistItems.list](https://developers.google.com/youtube/v3/docs/playlistItems/list)
  - `playlists.list` returns `playlistOperationUnsupported` because "you can't list your watch later playlist." [playlists.list](https://developers.google.com/youtube/v3/docs/playlists/list)
  - **Workaround for the product:** the rider keeps an ordinary playlist (for example "Ride queue") and uses it in place of Watch Later. Its items can be read normally.

### Search

- `search.list` costs "1 unit in the Search Queries quota bucket", with a limit of 100 calls per day. [search.list](https://developers.google.com/youtube/v3/docs/search/list) [Quota costs](https://developers.google.com/youtube/v3/determine_quota_cost)
  - This changed on 1 June 2026: "API calls to the `videos.insert` and `search.list` methods will be charged to their own respective quota buckets." [Revision history](https://developers.google.com/youtube/v3/revision_history)
  - Older guides say a search costs 100 units out of the shared 10,000. That no longer applies.
- Useful filters:
  - `type=video`
  - `videoDuration`: `short` (under 4 min), `medium` (4–20 min) or `long` (over 20 min). Requires `type=video`.
  - `channelId`
  - `publishedAfter`
  - `order=date`
  - `relevanceLanguage`

  `maxResults` goes up to 50. Results do not include durations. [search.list](https://developers.google.com/youtube/v3/docs/search/list)

### Durations, used to size the queue

- `videos.list` takes "a comma-separated list of YouTube video IDs (up to 50 IDs per request)". It drops IDs that are invalid or inaccessible. [videos.list](https://developers.google.com/youtube/v3/docs/videos/list) It costs 1 unit. [Quota costs](https://developers.google.com/youtube/v3/determine_quota_cost)
- `contentDetails.duration` is "an ISO 8601 duration" (for example `PT1H2M3S`). [videos resource](https://developers.google.com/youtube/v3/docs/videos)
- The same call can check whether a video will play:
  - `status.embeddable`
  - `snippet.liveBroadcastContent`: `live`, `upcoming` or `none`. Exclude live and upcoming videos from a timed queue.
  - `contentDetails.regionRestriction`

  [videos resource](https://developers.google.com/youtube/v3/docs/videos)

### Home feed

- `activities.list` with `home`: "Deprecated: Home activity feeds are no longer supported … returns an empty response when set to `true`." [activities.list](https://developers.google.com/youtube/v3/docs/activities/list)
- Its history: the parameter was deprecated in August 2016. By September 2016 it returned "items similar to what a logged-out YouTube user would see on the home page." It now returns nothing. [Revision history](https://developers.google.com/youtube/v3/revision_history)
- No other endpoint exposes personalised recommendations. The nearest thing is `videos.list?chart=mostPopular` (by region and category), which is not personalised. [videos.list](https://developers.google.com/youtube/v3/docs/videos/list) **Drop the home feed from the spec.**

### Quota

| Method | Cost | Bucket |
|---|---|---|
| `subscriptions.list`, `channels.list`, `playlists.list`, `playlistItems.list`, `videos.list`, `activities.list` | 1 unit | Default: 10,000 units/day |
| `search.list` | 1 unit | Search: 100 calls/day |
| `playlistItems.insert` (adding to a playlist) | 50 units | Default |

Source: [Quota costs](https://developers.google.com/youtube/v3/determine_quota_cost). Quotas reset at midnight Pacific Time. Going above the default requires an audit. [Revision history, 1 July 2021](https://developers.google.com/youtube/v3/revision_history)

Here is a rough cost for refreshing everything, assuming the rider has 200 subscriptions:

| Step | Units |
|---|---|
| `subscriptions.list` (4 pages) | 4 |
| `channels.list` to get uploads IDs (in batches) | ~4 |
| `playlistItems.list`, one call per channel | 200 |
| `videos.list` for durations of about 1,000 candidates (in batches of 50) | 20 |
| **Total** | **~230** |

That leaves plenty of room. Even a full refresh before each of 4 rides a week uses a small fraction of the 10,000 daily units. The 100-call search cap is generous for building a queue by hand.

The batching of `channels.list` is an assumption: its docs describe `id` as a comma-separated list, and I assume the same 50-ID batching that `videos.list` documents.

### OAuth scope and verification

- Scope: `https://www.googleapis.com/auth/youtube.readonly` ("View your YouTube account") covers every read above. Writing to a playlist would need `youtube` ("Manage your YouTube account"). [OAuth scopes](https://developers.google.com/identity/protocols/oauth2/scopes)
- **Personal mode is the best fit for this rider:**
  - "Personal mode apps are restricted exclusively to the creator's Google Account, do not require verification … do not display the 'unverified app' warning screen."
  - They are "not subject to the OAuth user cap or 7-day test user token expiration."
  - It is a one-time choice: the project can never be changed to External or Internal.

  [When is verification not needed](https://support.google.com/cloud/answer/13464323?hl=en) [Manage App Audience](https://support.google.com/cloud/answer/15549945?hl=en)
- **Avoid External with Testing status:** a Testing app "is issued a refresh token expiring in 7 days" unless it only asks for name, email or profile scopes. [OAuth 2.0 overview](https://developers.google.com/identity/protocols/oauth2) The rider would have to sign in again every week.
- **External with In production status, unverified:** allowed for personal use (under 100 users, all known personally), but the rider has to click through the "unverified app" screen. [When is verification not needed](https://support.google.com/cloud/answer/13464323?hl=en)
- **Not confirmed:** the Personal mode pages don't say whether Android-type OAuth clients are supported. Check this when the project is created.

### Policy constraints that affect the design

From the [YouTube API Services Developer Policies](https://developers.google.com/youtube/terms/developer-policies):

- **Caching:** stored API data (titles, durations and so on) must be deleted or refreshed within 30 days (III.E.4). A cached candidate pool is fine as long as it is refreshed regularly.
- **Video content:** you can't download or cache audiovisual content without approval (III.E.1).
- **Player:** you can't "modify, build upon, or block any portion or functionality of a YouTube player" (III.I.6), or interfere with ads (III.I.5).

The policies say nothing explicit about queues or about overlays next to the player. That question belongs to the TV-architecture ticket.

## Conclusion: feasible queue sources

1. **Recent uploads from subscriptions.** This is the main source and costs very little quota. Use uploads playlists, not search.
2. **The rider's own playlists, plus Liked.** Fully supported.
3. **Search.** Supported, with 100 searches a day, which is ample.
4. **Sizing.** Batch `videos.list` calls get durations, embeddability and live status, so the queue can be filled to the ride length with a little over-fill.
5. **Not feasible:**
   - **Watch Later.** Swap in a user-made "Ride queue" playlist.
   - **Personalised home feed.** No API exposes it. Drop it from the spec.

Use the `youtube.readonly` scope with an OAuth project in Personal mode: no verification, no warning screen and no 7-day token expiry.
