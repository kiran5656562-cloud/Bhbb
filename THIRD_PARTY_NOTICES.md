# Third-Party Software Notices & Licensing

## Stockfish Chess Engine (GPL-3.0-or-later)

Stockfish Live Assistant launches the official **Stockfish** chess engine locally via its UCI interface (`ProcessBuilder` / stdin / stdout).

- **Component:** Stockfish (including embedded NNUE evaluation networks)
- **Upstream Source Repository:** https://github.com/official-stockfish/Stockfish
- **Official Website:** https://stockfishchess.org/
- **License:** GNU General Public License v3.0 or later (`GPL-3.0-or-later`)

In accordance with the GNU General Public License v3.0:
1. Full source code for the Stockfish engine used by this application is publicly available at `https://github.com/official-stockfish/Stockfish` and compiled unmodified during automated CI builds using the Android NDK (`ARCH=armv8 COMP=ndk`, API 26+, embedded NNUE via `make net`).
2. A copy of the GNU General Public License v3.0 is included in `LICENSE_STOCKFISH_GPLv3.txt` (and `THIRD_PARTY_STOCKFISH_COPYING.txt` captured from the Stockfish repository during CI builds).
3. Any redistribution of APKs containing the compiled Stockfish binary must preserve this attribution and comply with GPL-3.0 terms.
