#pragma once

namespace win {

// Pauses whatever plays through the Windows media controls (browser video, players).
void pauseMedia();

enum class MediaKey { Previous, PlayPause, Next };

// Presses the keyboard's media key: Windows passes it to the current player.
void pressMediaKey(MediaKey key);

} // namespace win
