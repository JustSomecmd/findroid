mkdir -p /tmp/mock
LENGTH=60 python3 .tryout/servers.py /tmp/mock > /tmp/mock.out 2>&1 &
for i in $(seq 60); do grep -q ready /tmp/mock.out && break; sleep 1; done
cat /tmp/mock.out
MOCK=/tmp/mock SHOTS=shots python3 .tryout/home.py apk/app.apk
code=$?
tail -40 /tmp/mock/requests.log | cut -c1-160
exit $code
