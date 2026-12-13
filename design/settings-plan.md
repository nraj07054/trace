# Settings redesign: built (2026-12-13), not committed

Latest mockup: `settings-bento.html` / `settings-bento.png` (bento tiles, v3). Older list version: `settings-simple.png`. Nothing is built yet.

## Agreed
- Big centred profile at the top: avatar with a soft glow, name, UPI ID underneath, and an "Edit profile" button that changes name, avatar and UPI ID in one place.
- Theme (Light / Dark / Auto) and Currency (₹ $ € £) chosen right on the page.
- Lock-screen quick-add: one switch with a status line ("● Works on this phone"). The long help shows only while it isn't working yet.
- Clink lab is removed (Split replaces it).
- UPI ID moves into the profile.
- Soft blurred colour background, as on the Split screens.

## Changes still to make to the mockup
- **The whole screen needs a fresh, different look**, not only Categories. The user feels v2 is still the usual list of rows. Look on Dribbble for nicer settings layouts first, then redesign the whole screen.
- **Support Trace:** keep the earlier "Enjoying Trace?" card (Ko-fi), not a plain row. The user liked it.
- **Categories:** make it something different from the usual row, since that row style is already used in many places; for example, show the category colour chips or icons inline.

## Next steps
1. ~~Search Dribbble~~ done: v3 uses bento tiles (theme previews, currency and categories tiles, lock-screen preview tile, support card).
2. Update the mockup and get approval.
3. Build it in `ui/settings/SettingsScreen.kt`.

## UPI ID in Lend & borrow (mockup: `upi-prompt.png`)
- **Pop-up:** appears the first time someone taps Request or Show QR without a UPI ID. It's a bottom sheet with an example payment card at the top (sample QR, "Pay Nikhil ₹500", and the ID filling in as they type). Below: the UPI ID field, a "Where do I find it?" hint (GPay, PhonePe or Paytm → profile → UPI ID), a Save button, and a line saying it stays only on this phone.
- **Gentle question card** in Lend & borrow, for people who haven't added one. It's an offer, never pressure:
  "Get paid back in one tap?" / "Add your UPI ID". Buttons: [Add UPI ID] and "Maybe later". Keep the text short (the user found the longer version too wordy). After "Maybe later" it doesn't come back.
- **Why a UPI ID is worth adding:** friends can pay instantly, and the request looks polished. Don't sell it as "faster payment".
- It can always be changed later in the Settings profile card.
