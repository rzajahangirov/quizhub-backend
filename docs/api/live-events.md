# Live session delivery

The initial transport is HTTP polling. Retrieve the host snapshot with the account JWT or the participant snapshot using the opaque participant bearer. Use the PIN only for the public lobby and join. Keep participant credentials out of URLs and logs.

Each snapshot has `id`, `state`, `sequence`, `serverTime`, `roundId` and the nullable `deadline`. Commands include the last seen sequence. A conflict or reconnect fetches a fresh snapshot. Clients discard older snapshots. Participant state omits answer keys until policy permits review. Only the host view can expose the roster. Host commands and accepted answers remain server-authoritative.

Future push event shape is `{sessionId, sequence, type, occurredAt}`. Types are LOBBY_UPDATED, SESSION_STARTED, ROUND_OPENED, ANSWER_ACCEPTED (private acknowledgement), ROUND_CLOSED, ROUND_REVEALED, LEADERBOARD_UPDATED, SESSION_FINISHED, SESSION_CANCELLED and STATE_RESYNC. A gap triggers full state fetch. No WebSocket channel or delivery guarantee exists in the polling contract.
