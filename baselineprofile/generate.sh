#!/usr/bin/env bash
#
# Generates the baseline profile on the emulator that android-emulator-runner has started.
#
# Why a file: the emulator-runner runs every line of the workflow's script in a shell of its own,
# so a loop cannot live in the workflow itself.
#
# Why a loop: the emulator sometimes dies in the middle of a run. adb then reports "device
# offline", the test ends with "Test run failed to complete", and the test packages cannot be
# uninstalled. That is a failure of the emulator, not of the app or of the generator. When only
# Android has crashed it comes back by itself within a minute or so; when the emulator program
# itself has stopped, this script starts it again, because the emulator-runner starts it only
# once per step. The next attempt then runs on the same AVD: the playlist is already saved in
# the app, so the generator skips the form.
# A test that fails while the emulator is healthy is tried again as well, because the usual
# cause is timing (the channel list not yet on screen when it was looked for).
# Every attempt leaves its evidence in baselineprofile/diagnostics/.
#
# Environment:
#   PLAYLIST_URL     the sample playlist the generator adds to the app (required)
#   EMULATOR_OPTIONS the emulator's command line options, the same as the emulator-runner's
#                    "emulator-options" input (required, used only to start it again)
#   ANDROID_SERIAL   the emulator; set by the emulator-runner (emulator-5554 otherwise)
#   AVD_NAME         the AVD the emulator-runner created (test, which is that action's default)
#   ATTEMPTS         how many tries at most (3)
set -u

cd "$(dirname "$0")/.."
PLAYLIST_URL=${PLAYLIST_URL:?PLAYLIST_URL is not set}
EMULATOR_OPTIONS=${EMULATOR_OPTIONS:?EMULATOR_OPTIONS is not set}
ATTEMPTS=${ATTEMPTS:-3}
export ANDROID_SERIAL=${ANDROID_SERIAL:-emulator-5554}
PORT=${ANDROID_SERIAL#emulator-}
AVD_NAME=${AVD_NAME:-test}
ADB=$(command -v adb)

# No adb call may hang: after a crash, adb otherwise waits for the device forever.
adb() { timeout 60 "$ADB" "$@"; }

# What adb makes of the emulator right now: "device", "offline", or nothing.
device_state() { timeout 30 "$ADB" get-state 2>/dev/null | tr -d '\r' | tail -n 1; }

# True once Android answers adb again and has finished booting. Waits for up to five minutes;
# a cold boot takes about half a minute.
wait_for_android() {
    local deadline=$((SECONDS + 300)) boot state
    while ((SECONDS < deadline)); do
        state=$(device_state)
        if [[ $state == device ]]; then
            boot=$(timeout 30 "$ADB" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')
            [[ $boot == 1 ]] && return 0
        fi
        sleep 5
    done
    return 1
}

# The emulator program, as the emulator-runner starts it: ".../emulator -port 5554 -avd test ...".
EMULATOR_PROCESS="/(emulator|qemu-system-x86_64) -port $PORT -avd"

# True while the emulator program is running. Android can be down while it is not.
emulator_running() { pgrep -f -- "$EMULATOR_PROCESS" >/dev/null 2>&1; }

# Starts the emulator again with what the emulator-runner used for it.
restart_emulator() {
    echo "The emulator program has stopped. Starting it again."
    nohup "$ANDROID_HOME/emulator/emulator" -port "$PORT" -avd "$AVD_NAME" $EMULATOR_OPTIONS >/dev/null 2>&1 &
}

# Everything that can explain a failed attempt, where the workflow's artifact step finds it.
#   $1 the attempt; $2 "final" for the last one, which also gets a full system report.
save_diagnostics() {
    local dir=baselineprofile/diagnostics/attempt-$1
    mkdir -p "$dir"
    # What the test said, without Gradle's stack trace around it.
    find baselineprofile/build/outputs -name '*.xml' -path '*androidTest-results*' \
        -exec grep -h -B 3 -A 60 '<failure' {} + >"$dir/test-failures.txt" 2>/dev/null
    {
        echo "Memory of the runner (MB):"
        free -m
        echo
        echo "Emulator program:"
        pgrep -af -- "$EMULATOR_PROCESS" || echo "not running"
    } >"$dir/host.txt"
    if [[ $(device_state) == device ]]; then
        adb logcat -d -b all -v threadtime -t 20000 >"$dir/logcat.txt" 2>&1
        # Android files crashes of the system and of apps here, and the kernel log of a boot
        # that panicked. They survive a restart, so they are there even if Android rebooted.
        adb shell dumpsys dropbox --print >"$dir/dropbox.txt" 2>&1
        adb shell getprop >"$dir/getprop.txt" 2>&1
        adb shell ls -l /sys/fs/pstore >"$dir/pstore.txt" 2>&1
        if [[ $2 == final ]]; then
            # The complete system report: logs, kernel log, crashes, memory. Takes a minute or two.
            timeout 300 "$ADB" bugreport "$dir/bugreport.zip" >/dev/null 2>&1
        fi
    else
        echo "Android was not answering adb after this attempt, so it has no logcat." >"$dir/logcat.txt"
    fi
    echo "--- Why attempt $1 failed, as the test reported it ---"
    head -n 80 "$dir/test-failures.txt" 2>/dev/null
    echo "--- End of the test report of attempt $1 ---"
}

mkdir -p baselineprofile/diagnostics
for ((attempt = 1; attempt <= ATTEMPTS; attempt++)); do
    log=baselineprofile/diagnostics/gradle-attempt-$attempt.log
    echo "::group::Generate the baseline profile (attempt $attempt of $ATTEMPTS)"
    gradle :app:generateReleaseBaselineProfile --no-daemon \
        "-Pandroid.testInstrumentationRunnerArguments.playlist=$PLAYLIST_URL" 2>&1 | tee "$log"
    status=${PIPESTATUS[0]}
    echo "::endgroup::"
    ((status == 0)) && exit 0

    kind=retry
    ((attempt == ATTEMPTS)) && kind=final
    save_diagnostics "$attempt" "$kind"
    ((attempt < ATTEMPTS)) || break

    # Only a failed run on the emulator is worth another try, not a build that does not compile.
    if ! grep -q 'connectedNonMinifiedReleaseAndroidTest FAILED' "$log"; then
        echo "The build failed before the test could run, so another attempt would fail the same way."
        break
    fi
    emulator_running || restart_emulator
    echo "Waiting for the emulator's Android before the next attempt."
    if ! wait_for_android; then
        echo "::error::Android did not come back within five minutes. Run the workflow again."
        break
    fi
done

echo "::error::The baseline profile could not be generated in $attempt attempt(s). The profile-failure artifact has the test report, logcat and crash reports under baselineprofile/diagnostics/."
exit 1
