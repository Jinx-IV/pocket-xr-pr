# Security

Pocket XR runs with powerful permissions:
- an accessibility service that taps on the glasses' display;
- shell access through its own helper, started over Wireless debugging, to create windows and start apps;
- access to the glasses' camera and their USB network.

Please report anything that could let another app or person misuse those permissions **privately**, not in a public
issue.

## How to report

- **On GitHub:** use "Report a vulnerability" on the Security tab (private vulnerability reporting).
- **By email:** connect@mikehaye.com, with "Pocket XR security" in the subject.

Include:
- what the problem is;
- how to reproduce it;
- which version you tested.

You'll get a reply within a week. Once a fix is released, you'll be credited if you'd like to be.

## Supported versions

Only the latest release gets security fixes.

## Thanks

- Jinx-IV found and reported the PC screens and PC helper issues fixed in Pocket XR 1.6.99, PC helper 1.5 and Pocket XR
  for Steam Deck 0.7.28, and sent tested patches ([GHSA-w452-ww88-84gc](https://github.com/pocket-xr/pocket-xr/security/advisories/GHSA-w452-ww88-84gc)).
- Jinx-IV found and reported that other apps on the phone could open the PC screens and the phone screen window, fixed in
  Pocket XR 1.9.2, and suggested the fix
  ([GHSA-f52h-5w94-2mrx](https://github.com/pocket-xr/pocket-xr/security/advisories/GHSA-f52h-5w94-2mrx)).
