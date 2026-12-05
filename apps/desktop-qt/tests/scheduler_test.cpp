#include "core/keys.h"
#include "core/scheduler.h"

#include <QTest>

#include <functional>

using namespace cm;

namespace {

constexpr qint64 kMin = 60'000;
using Tweak = std::function<void(Inputs &)>;

Inputs inputs(qint64 nowMs) {
    Inputs i;
    i.nowMs = nowMs;
    i.tickSecs = 60;
    return i;
}

struct Shown {
    qint64 minute;
    Action action;
};

// Runs one tick per minute from `start` to `end` (minutes), returning the first action.
std::optional<Shown> run(Planner &p, Reminders &r, int start, int end, const Tweak &tweak = {}) {
    for (int m = start; m < end; ++m) {
        Inputs i = inputs(m * kMin);
        if (tweak)
            tweak(i);
        if (const auto action = p.tick(r, i))
            return Shown{m, *action};
    }
    return std::nullopt;
}

const Tweak playing = [](Inputs &i) {
    i.blocking = true;
    i.anyGameRunning = true;
};

} // namespace

class SchedulerTest : public QObject {
    Q_OBJECT

private slots:
    void restAppearsAfterTheIntervalOfActivity() {
        Planner p;
        Reminders r;
        const auto shown = run(p, r, 1, 60);
        QVERIFY(shown);
        QCOMPARE(shown->minute, 20);
        QVERIFY(shown->action.kind == Kind::Rest && shown->action.pauseKey.isEmpty());
    }

    void idleTimeDoesNotAdvanceTheRestTimer() {
        Planner p;
        Reminders r;
        QVERIFY(!run(p, r, 1, 100, [](Inputs &i) { i.userIdle = true; }));
    }

    void restIsOffWhenEyeBreaksAreDisabled() {
        Planner p;
        Reminders r;
        QVERIFY(!run(p, r, 1, 100, [](Inputs &i) { i.eyesBreakEnabled = false; }));
    }

    void blockingGameDelaysRestUntilTheGracePeriodEnds() {
        Planner p;
        Reminders r;
        QVERIFY(!run(p, r, 1, 90, playing));
        QVERIFY(r.rest.pending);
        const auto shown = run(p, r, 90, 200);
        QVERIFY(shown);
        QCOMPARE(shown->minute, 95);
        QVERIFY(shown->action.kind == Kind::Rest);
    }

    void restartingTheGameWithinTheGracePeriodSkipsTheOverlay() {
        Planner p;
        Reminders r;
        r.request(Kind::Exercises);
        QVERIFY(!run(p, r, 1, 10, playing));
        // Closed at 10, relaunched at 13 (crash), closed again at 40.
        QVERIFY(!run(p, r, 10, 13));
        QVERIFY(!run(p, r, 13, 40, playing));
        const auto shown = run(p, r, 40, 100);
        QVERIFY(shown);
        QCOMPARE(shown->minute, 45);
        QVERIFY(shown->action.kind == Kind::Exercises);
    }

    void exercisesComeBeforeRest() {
        Planner p;
        Reminders r;
        r.request(Kind::Exercises);
        r.request(Kind::Rest);
        QVERIFY(p.tick(r, inputs(kMin))->kind == Kind::Exercises);
        QVERIFY(p.tick(r, inputs(2 * kMin))->kind == Kind::Rest);
    }

    void nothingNewIsShownOverAnOpenOverlay() {
        Planner p;
        Reminders r;
        r.request(Kind::Rest);
        Inputs i = inputs(kMin);
        i.overlayBusy = true;
        QVERIFY(!p.tick(r, i));
        QVERIFY(r.rest.pending);
    }

    void snoozeForMinutesComesBackAtThatTime() {
        Planner p;
        Reminders r;
        r.snooze(Kind::Exercises, 15, 0);
        QVERIFY(!run(p, r, 1, 15));
        const auto shown = run(p, r, 15, 30);
        QVERIFY(shown);
        QCOMPARE(shown->minute, 15);
        QVERIFY(shown->action.kind == Kind::Exercises);
    }

    void snoozeUntilTheGameClosesWaitsForItPlusTheGracePeriod() {
        Planner p;
        Reminders r;
        r.snooze(Kind::Exercises, std::nullopt, 0);
        // A Casual game keeps running. Eye breaks are off so only the exercises are tested.
        QVERIFY(!run(p, r, 1, 30, [](Inputs &i) {
            i.anyGameRunning = true;
            i.eyesBreakEnabled = false;
        }));
        const auto shown = run(p, r, 30, 100, [](Inputs &i) { i.eyesBreakEnabled = false; });
        QVERIFY(shown);
        QCOMPARE(shown->minute, 35);
        QVERIFY(shown->action.kind == Kind::Exercises);
    }

    void casualGameInTheForegroundHandsOverItsPauseKey() {
        Planner p;
        Reminders r;
        const auto shown = run(p, r, 1, 60, [](Inputs &i) {
            i.anyGameRunning = true;
            i.casualPauseKey = "Esc";
        });
        QVERIFY(shown);
        QCOMPARE(shown->action.pauseKey, "Esc");
    }

    void pauseKeys() {
        QCOMPARE(keyToVk(" Escape ").value_or(0), 0x1Bu);
        QCOMPARE(keyToVk("F12").value_or(0), 0x7Bu);
        QCOMPARE(keyToVk("f").value_or(0), 0x46u);
        QCOMPARE(keyToVk("p").value_or(0), 0x50u);
        QVERIFY(!keyToVk("F13"));
        QVERIFY(!keyToVk(""));
        QVERIFY(!keyToVk("й"));
    }
};

QTEST_GUILESS_MAIN(SchedulerTest)
#include "scheduler_test.moc"
