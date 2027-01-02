export LENGTH=180 
mkdir -p /tmp/mock
python3 tryout/servers.py /tmp/mock > /tmp/mock.out 2>&1 &
for i in $(seq 90); do grep -q ready /tmp/mock.out && break; sleep 1; done
cat /tmp/mock.out
MOCK=/tmp/mock SHOTS=shots python3 tryout/litup.py apk/app.apk
code=$?
tail -40 /tmp/mock/requests.log | cut -c1-160
exit $code
