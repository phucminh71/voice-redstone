# Voice Redstone

Say a keyword in Simple Voice Chat near a sculk sensor and it sends a redstone signal.

## Config

Fabric: `config/voiceredstone/config.json`. Paper: `plugins/VoiceRedstone/config.json`. Apply changes with `/voiceredstone reload`.

| Option | Default | What it does |
|---|---|---|
| `language` | `en-us` | Model folder to load from `modelPath` |
| `modelPath` | `config/voiceredstone/models` (Paper: `plugins/VoiceRedstone/models`) | Where speech models are stored |
| `downloadModel` | `true` | Download the English model on first start. Set `false` to install it yourself |
| `recognizerThreads` | `2` | CPU threads used for recognition |
| `maxRecognizers` | `16` | Most players recognized at once |
| `fullRangeDb` | `-20.0` | Voice level heard from 16 blocks away. Every 6 dB quieter halves the range, down to 2 blocks |
| `debug` | `false` | Log what the recognizer hears |

## Permissions

Paper: `voiceredstone.edit` lets players edit keywords with the echo shard menu, and everyone has it by default. `voiceredstone.admin` adds the `/voiceredstone` commands and unbreakable sensors, and operators have it by default.

Fabric: everyone can edit keywords unless `/gamerule voiceredstone:players_edit_keywords false`. Commands are for operators only.

## Other languages

1. Download a small model for your language from https://alphacephei.com/vosk/models
2. Unzip it into `modelPath`, so it becomes for example `config/voiceredstone/models/vn`
3. Set `language` to the folder name (`vn`) and run `/voiceredstone reload`

Only words the model knows can be used as keywords. The menu tells you when a word is unknown.
