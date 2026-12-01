# Changelog

## Unreleased

- A queued text is handed to the phone under a 60-second lease, so a slow sent report no longer makes the phone send it again.
- The phone writes each text to a send journal before the radio call and never sends the same text twice, even after a restart or a lost report. Lost reports are retried on the next poll.
- The phone moves its SMS cursor only after the desk stored the rows, and uploads history in pages of 200, so a network drop no longer loses replies.
- A sent copy that reaches the desk after a long offline period is matched to its queued text instead of showing twice.
- The rate cap and lease can be set with SIMDESK_RATE_CAP and SIMDESK_LEASE_MS.

- The gateway is complete. The live inbox is https://simdesk.induswebagency.com.
- The phone sends queued texts and brings replies back into the same conversation.
- The inbox can be filtered to unread replies.
- The public desk asks for the operator key. The page does not receive it.

## 0.1.0

- Initial public release.
