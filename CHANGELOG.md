## 0.4.3

- Open offline HTML reports with interactive charts and zoom, and restore SVG previews. Keep creation assets within their own folder.
- Preserve HTML standards mode and explicit text encoding. Let the page use the available sheet height for scrolling.
- Keep hyphenated names and versions visible in prose.

## 0.4.2

- Keep the server’s recent memory order and hide attachment and local path titles.
- Show eight recent topics in single-line glass pills. Expand the list for more topics or tap a phrase to search. Give each pill a 48 dp touch target and keep long labels within the search field during motion.

## 0.4.1

- Load memory sections on demand, page through events and render the sleep preview in small batches.
- Show sticker pairs as separate rows, page through Studio messages and split long text previews into readable chunks.
- Limit concurrent JSON requests to four and retry safe requests when the relay is busy. New relay installations default to twelve streams.
- Keep search filters and event details in sync, preserve calendar titles and avoid gaps between cached and live Studio messages.
- Render long memory and result lists on demand. Retry busy writes only for asynchronous operations with a deduplication ID.
