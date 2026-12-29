python3 tryout/servers.py /tmp/mock > /tmp/mock.out 2>&1 &
for i in $(seq 60); do grep -q ready /tmp/mock.out && break; sleep 1; done
cat /tmp/mock.out
export APP=dev.jdtech.jellyfin.custom
MOCK=/tmp/mock SHOTS=shots python3 tryout/update.py old/app.apk new/app.apk
code=$?
echo "=== requests not answered well"; grep -E -- "-> (4|5|failed|gone)" /tmp/mock/requests.log | sed -E 's/^[0-9.]+ //' | sort | uniq -c | sort -rn | head -40
echo "=== the app's log"; timeout 60 adb logcat -d | grep -E "$(timeout 20 adb shell pidof $APP | tr -d '\r' | awk '{print $1}')" | grep -E " [WEF] |Exception" | tail -${LOGLINES:-60} | cut -c1-400
exit $code
