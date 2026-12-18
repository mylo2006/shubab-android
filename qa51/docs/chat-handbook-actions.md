# SHUBAB QA57: on-device handbook and action routing

QA57 stacks on the QA55 chat and source-analysis UI. It reuses all 18 topics
in the installed Studio Guide and the built-in control glossary. The Korean
SHUBAB 1.8.1 full handbook and the short six-page edition were checked as
references for user wording and common troubleshooting; the installed UI
remains the source of truth. No older screenshots, songs, private chats,
or exported documents are shipped as app assets.

The guide distinguishes the original player from the processed output,
the original drums/bass boost from adding new instruments, original BPM
analysis from player speed, a complete mix from separate stems, and MIDI
notes from rendered audio. Context checks currently include loaded track type,
original/processed comparison, global FX, and the EQ switch. They do not
infer the actual cause of bad acoustics or claim the separator removed all
vocal bleed. Only intentional navigation opens a real existing editor.
Recommendations never write settings or send files automatically.

Examples:
- “가능한거 전부나열” opens the existing actionable list.
- “Eq를 어떻게 조정하는거 좋아” gives listening suggestions without changing an EQ setting.
- “드럼 세팅” explains the editor; “드럼 설정 열어줘” opens Beat & Drums.
- “BPM이 절반으로 나와” explains checking a 2×/½ interpretation, not changing playback speed.
- “이곡을 보커더로 합성해줘” starts a separate Classic preview player on a vocal stem.
  With a full mix it offers an explicit button to split at most a 12-second excerpt in
  memory and preview voice plus backing. The existing on-device separator may
  fetch its verified ~67 MB model; no source audio is uploaded by this route.
  The preview does not commit an edit or export the full song.
- “보코더 걸지 마” will not apply or export a change.

There is no hosted training, API key, or paid model. This is not coverage for
every natural expression, every knob, or every possible defect. For unsupported
actions, the menu and manual are preferable to pretending the action ran.
