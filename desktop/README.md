# Dot Desktop · Windows 11

Install Python 3.10 or newer with the Python launcher. Pair your own phone and PC in Windows Bluetooth settings. On Android, open Dot Studio → Laptop Remote → Connect Windows Companion and select the PC. Within 90 seconds run Start-Dot.cmd and enter the phone's Bluetooth address from About phone → Status. Use classic Bluetooth, not a Wi-Fi MAC.

Keep Dot's remote page open. Focus PowerPoint or Impress for slide controls. PC health prints memory use and processor count on the PC. Close the window or disconnect on the phone to stop. Reconnect if the phone sleeps. Only the nine built-in controls are accepted. No shell input, unattended service, extra Python packages or administrator access is required.

Hardware verification before use should cover pairing, rejection of a different computer, slide controls, reconnect and lock. Test the parser with python -m unittest from this folder.

## Connection checks

Use the phone and desktop code from the same revision. The desktop must acknowledge the session within six seconds. Only one command can be pending. Acknowledgement means the Windows handler accepted the request. It cannot verify the final UI state of another application. If no acknowledgement arrives within four seconds, Dot closes the connection. Check the PC before repeating a command, since it may already have run.

To reconnect, choose the paired PC again on the phone, then press Enter in the desktop window. Type Q to exit. An interrupted command is never resent automatically.
