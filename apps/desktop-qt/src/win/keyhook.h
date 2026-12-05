#pragma once

#include <functional>

// Observes (never blocks) a single key. The low-level hook is installed only
// while waiting; call from the main thread.
namespace win::keyhook {

void waitForKey(unsigned vk, std::function<void()> pressed);
void cancel();

} // namespace win::keyhook
