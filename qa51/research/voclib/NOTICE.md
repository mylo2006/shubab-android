# SHUBAB candidate: voclib
Original from https://github.com/blastbay/voclib/tree/ffccd73b84e2a41b1f06d85ea703fd481ae8c9bb
- voclib.h Git blob a0a14363f663aaaf453851896a892a9c8b7f1d89; verified via git hash-object.
- README Git blob 778e7e8c149b863e4f94ccebf0ab8489923b7868.
- MIT No Attribution / Unlicense; original text is retained in voclib.h and UPSTREAM-README.md.
- Kotlin port is limited to the mono bank/envelope and uses separate attack/release, brightness and Nyquist protection. Native equivalence fixture generated with 48 kHz, 24 bands, four filters, 30 ms.
- Native harness uses pinned header directly; upstream vocshell.c was unavailable at root, so the minimal wrapper replaces the shell only, not the DSP.
- FluidSynth is used through system library and external TimGM6mb SoundFont (GPL-2) for private host render tests only. Neither library, soundfont nor user audio is redistributed or embedded. Mobile integration and license obligations remain open.
