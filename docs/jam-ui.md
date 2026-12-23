# Jam screen interaction update

The active jam has one hierarchy: room name and Invite, connection/listener summary, current-song card with transport and live timeline, then Up next. The persistent mini-player is hidden on this screen because the room already provides transport controls; it remains available on other tabs.

- Tap the listener summary for names and host/you labels.
- Tap Invite for Copy/Share actions. The raw code is hidden until Show invite code is selected.
- Tap Add songs to search owned music in a bottom sheet. This still grants access only to the selected song.
- Track overflow menus retain remove, future-only move-up, and owner-only unshare actions.
- Jam options hold leave/end actions, with clear confirmations for their effects.
- Played entries are collapsed into history. Shared-library forms are reached from the landing screen rather than repeated below an active room.
- Create/join forms use focused dialogs. Pasted codes normalize whitespace and case and require the complete 64-character code before submission.

Invitation codes remain the existing random server-generated secrets. The client caches its generated token and server expiry in memory by scope/resource so reopening Invite in the same process does not rotate the code. Replacing a code is explicit and confirmed; disabling it still uses the authenticated server RPC. The cache clears on account changes and is not persisted. After process restart, creating an invite can still issue a new code because the server retains only its hash.

The native Compose design uses the established Fredoka typeface, Boppi palette, rounded surfaces, icon transport controls, labeled accessibility actions, and scrollable panels. No backend migration or room-command changes are part of this layout update.
