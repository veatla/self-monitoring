cmake_minimum_required(VERSION 3.21)
project(control-myself VERSION 0.1.0 LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(Qt6 6.8 REQUIRED COMPONENTS Widgets Sql Network WebSockets Multimedia MultimediaWidgets Test)
qt_standard_project_setup()

# Release builds get the version from the git tag.
if(NOT CM_VERSION)
    set(CM_VERSION ${PROJECT_VERSION})
endif()

# Settings, storage, day rules and the scheduler: no UI, covered by tests.
qt_add_library(cm-core STATIC
    src/core/days.cpp
    src/core/days.h
    src/core/db.cpp
    src/core/db.h
    src/core/health.cpp
    src/core/health.h
    src/core/keys.cpp
    src/core/keys.h
    src/core/scheduler.cpp
    src/core/scheduler.h
    src/core/settings.cpp
    src/core/settings.h
)
target_include_directories(cm-core PUBLIC src)
target_link_libraries(cm-core PUBLIC Qt6::Core Qt6::Sql)

# Sync with the server and its change notifications.
qt_add_library(cm-sync STATIC
    src/sync/http.cpp
    src/sync/http.h
    src/sync/protocol.cpp
    src/sync/protocol.h
    src/sync/realtime.cpp
    src/sync/realtime.h
    src/sync/sync_client.cpp
    src/sync/sync_client.h
)
target_link_libraries(cm-sync PUBLIC cm-core Qt6::Network Qt6::WebSockets)

# Gallery requests, uploads and video previews.
qt_add_library(cm-media STATIC
    src/media/gallery_lock.cpp
    src/media/gallery_lock.h
    src/media/media_api.cpp
    src/media/media_api.h
    src/media/uploader.cpp
    src/media/uploader.h
    src/media/video_thumb.cpp
    src/media/video_thumb.h
)
target_link_libraries(cm-media PUBLIC cm-sync Qt6::Gui Qt6::Multimedia)

# Self-update from GitHub Releases.
qt_add_library(cm-update STATIC
    src/update/auto_update.cpp
    src/update/auto_update.h
    src/update/updater.cpp
    src/update/updater.h
)
target_include_directories(cm-update PUBLIC src)
target_link_libraries(cm-update PUBLIC Qt6::Network)

qt_add_library(cm-ui STATIC
    src/ui/gallery_gate.cpp
    src/ui/gallery_gate.h
    src/ui/gallery_page.cpp
    src/ui/gallery_page.h
    src/ui/media_viewer.cpp
    src/ui/media_viewer.h
    src/ui/thumbs.cpp
    src/ui/thumbs.h
    src/ui/tile_grid.cpp
    src/ui/tile_grid.h
    src/ui/calendar_page.cpp
    src/ui/calendar_page.h
    src/ui/line_chart.cpp
    src/ui/line_chart.h
    src/ui/main_window.cpp
    src/ui/main_window.h
    src/ui/settings_page.cpp
    src/ui/settings_page.h
    src/ui/dialogs.cpp
    src/ui/dialogs.h
    src/ui/login_dialog.cpp
    src/ui/login_dialog.h
    src/ui/rest_view.cpp
    src/ui/rest_view.h
    src/ui/snooze_bar.cpp
    src/ui/snooze_bar.h
    src/ui/theme.cpp
    src/ui/theme.h
    src/ui/today_form.cpp
    src/ui/today_form.h
)
target_link_libraries(cm-ui PUBLIC cm-core cm-media Qt6::Widgets Qt6::MultimediaWidgets)

qt_add_executable(control-myself WIN32
    src/main.cpp
    src/controller.cpp
    src/controller.h
    src/game_watch.cpp
    src/game_watch.h
    src/hotkeys.cpp
    src/hotkeys.h
    src/overlay.cpp
    src/overlay.h
    src/win/autostart.cpp
    src/win/autostart.h
    src/win/keyhook.cpp
    src/win/keyhook.h
    src/win/media_pause.cpp
    src/win/media_pause.h
    src/win/session.cpp
    src/win/single_instance.cpp
    src/win/single_instance.h
    src/win/session.h
    src/win/system.cpp
    src/win/system.h
)
target_compile_definitions(control-myself PRIVATE UNICODE _UNICODE CM_VERSION="${CM_VERSION}")
target_link_libraries(control-myself PRIVATE cm-ui cm-sync cm-update user32 wtsapi32)

enable_testing()
foreach(name core scheduler sync media ui update)
    qt_add_executable(${name}-test tests/${name}_test.cpp)
    target_link_libraries(${name}-test PRIVATE cm-ui cm-sync cm-update Qt6::Test)
    add_test(NAME ${name} COMMAND ${name}-test)
endforeach()
