"""Verify the actual debug app on a disposable offline Android emulator.
Only an ephemeral, externally generated fixture signer is used; nothing is published.
"""
import base64, datetime as dt, json, os, re, subprocess, tempfile, time, uuid
from pathlib import Path

PKG = "com.ahmedsalembinshamlh.quizu"
MAIN = PKG + "/" + PKG + ".MainActivity"
GATE = PKG + "/io.owner.licensing.ActivationActivity"
KEY = Path(os.environ["OWNER_V2_TEST_PRIVATE_KEY"])

def adb(*args, check=True):
    return subprocess.run(["adb",*args],capture_output=True,text=True,check=check,timeout=90).stdout

def token(product,device,nonce,seconds):
    start=dt.datetime.now(dt.timezone.utc).replace(microsecond=0)
    data={"Version":"2","Product":product,"Device":device,"Nonce":nonce,
          "IssuedUtc":start.strftime("%Y-%m-%dT%H:%M:%SZ"),
          "ExpiresUtc":(start+dt.timedelta(seconds=seconds)).strftime("%Y-%m-%dT%H:%M:%SZ"),
          "LicenseId":str(uuid.uuid4())}
    payload=json.dumps(data,separators=(",",":")).encode()
    with tempfile.TemporaryDirectory() as temp:
        path=Path(temp)/"payload";path.write_bytes(payload)
        signature=subprocess.check_output(["openssl","dgst","-sha256","-sign",str(KEY),
            "-sigopt","rsa_padding_mode:pss","-sigopt","rsa_pss_saltlen:32","-sigopt","rsa_mgf1_md:sha256",str(path)])
    return base64.b64encode(payload).decode()+"."+base64.b64encode(signature).decode()

def probe(phase,**kwargs):
    cmd=["adb","shell","am","instrument","-w","-e","phase",phase]
    for k,v in kwargs.items():cmd.extend(["-e",k,v])
    result=subprocess.run(cmd+[PKG+".test/io.owner.licensing.Probe"],capture_output=True,text=True,timeout=100)
    fields=dict(re.findall(r"INSTRUMENTATION_RESULT: (\w+)=(.+)",result.stdout))
    assert result.returncode==0 and fields.get("proof")=="passed" and "INSTRUMENTATION_CODE: -1" in result.stdout,(phase,fields.get("proof","missing"))
    print("Passed",phase,fields.get("activation",fields.get("status")),flush=True)
    return fields

def wait_visible(activity, timeout=100):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        dump=adb("shell","dumpsys","activity","activities")
        if any(activity in line for line in dump.splitlines() if "mResumedActivity" in line or "topResumedActivity" in line):return
        time.sleep(2)
    raise AssertionError("Expected activity was not in foreground")

# Disconnect all emulator networking before launching the app. No API/login calls leave the VM.
adb("shell","cmd","connectivity","airplane-mode","enable")
adb("shell","svc","wifi","disable")
adb("shell","svc","data","disable")
assert adb("shell","settings","get","global","airplane_mode_on").strip()=="1"
assert adb("shell","settings","get","global","wifi_on").strip()=="0"
adb("shell","am","force-stop",PKG)
denied=subprocess.run(["adb","shell","am","start","-n",MAIN],capture_output=True,text=True)
assert "Permission Denial" in denied.stdout+denied.stderr or "not exported" in denied.stdout+denied.stderr
adb("shell","am","start","-n",GATE)
wait_visible("ActivationActivity")
started=time.monotonic()
r=probe("request")
assert r["status"]=="NOT_ACTIVATED"
v,product,device,nonce=r["request"].split(":")
assert (v,product)==("V2",PKG) and re.fullmatch("[0-9A-F]{64}",device) and re.fullmatch("[0-9A-F]{64}",nonce)
for value,expected in [(token("foreign.app",device,nonce,3600),"WRONG_APP"),
                       (token(PKG,"A"*64,nonce,3600),"WRONG_INSTALL"),
                       (token(PKG,device,"B"*64,3600),"INVALID"),
                       (token(PKG,device,nonce,-1),"INVALID"),
                       ("truncated","INVALID")]:
    assert probe("candidate",token=value)["activation"]==expected
    assert probe("status")["status"]=="NOT_ACTIVATED"
bad_signature=token(PKG,device,nonce,3600)
body,sig=bad_signature.split(".")
bad_signature=body+"."+("A" if sig[0]!="A" else "B")+sig[1:]
assert probe("candidate",token=bad_signature)["activation"]=="INVALID"
bad=token(PKG,"A"*64,nonce,3600)
assert probe("ui",token=bad,expected="This code is for another installation.")["status"]=="NOT_ACTIVATED"
good=token(PKG,device,nonce,240)
assert probe("ui",token=good,expected="VALID")["status"]=="VALID"
assert probe("candidate",token="truncated")["status"]=="VALID"
adb("shell","am","force-stop",PKG)
adb("shell","am","start","-n",GATE)
wait_visible(".MainActivity")
assert probe("status")["status"]=="VALID"
# Restore app after instrumentation, then use a short credential measured relative to request.
short=token(PKG,device,nonce,1)
assert probe("candidate",token=short)["activation"]=="EXPIRED"
assert probe("status")["status"]=="VALID"
assert probe("preserved")["status"]=="VALID"
# Issue a short-duration valid response relative to the existing boot challenge.
# The foreground timer must reopen the actual activation activity on expiry.
remaining=int(time.monotonic()-started)+40
fresh_short=token(PKG,device,nonce,remaining)
assert probe("candidate",token=fresh_short)["activation"]=="VALID"
adb("shell","am","force-stop",PKG)
adb("shell","am","start","-n",GATE)
wait_visible(".MainActivity")
wait_visible("ActivationActivity",timeout=90)
assert probe("preserved")["status"] in ("EXPIRED","NOT_ACTIVATED")
r2=probe("request")
_,_,dev2,nonce2=r2["request"].split(":")
assert dev2==device and nonce2!=nonce
good=token(PKG,dev2,nonce2,3600)
assert probe("candidate",token=good)["activation"]=="VALID"
# Reboot binds a fresh nonce; no old token can unlock the new session.
adb("reboot")
adb("wait-for-device")
for i in range(180):
    if adb("shell","getprop","sys.boot_completed").strip()=="1":break
    time.sleep(2)
else:raise AssertionError("Emulator reboot timeout")
adb("shell","input","keyevent","82")
assert probe("status")["status"]=="NOT_ACTIVATED"
assert probe("candidate",token=good)["activation"]=="INVALID"
assert probe("preserved")["status"]=="NOT_ACTIVATED"
adb("shell","am","start","-n",GATE)
wait_visible("ActivationActivity")
print("PASS V2 activation UI, wrong app/install/nonce, tampered/expired code, restart, reboot re-lock, protected file preserved")
