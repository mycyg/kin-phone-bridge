## 0.4.1

- Load memory sections on demand, page through events and render the sleep preview in small batches.
- Show sticker pairs as separate rows, page through Studio messages and split long text previews into readable chunks.
- Limit concurrent JSON requests to four and retry safe requests when the relay is busy. New relay installations default to twelve streams.
