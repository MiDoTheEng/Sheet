import subprocess as sp, re, time, glob, traceback
def sh(c): return sp.run(["adb","shell",c],capture_output=True,text=True).stdout
def dump():
    sh("uiautomator dump /sdcard/u.xml"); return sh("cat /sdcard/u.xml").replace("&amp;","&")
def find(t,n=6):
    for _ in range(n):
        for x in re.findall(r"<node[^>]*>",dump()):
            m=re.search(r' text="([^"]*)"',x).group(1); d=re.search(r'content-desc="([^"]*)"',x).group(1)
            if t in m or t==d:
                a=list(map(int,re.search(r'bounds="\[(-?\d+),(-?\d+)\]\[(-?\d+),(-?\d+)\]"',x).groups())); return (a[0]+a[2])//2,(a[1]+a[3])//2
        time.sleep(1)
    print("NOT FOUND",t); LOST.append(t); return None
LOST=[]
def tap(t,wait=2,n=6):
    p=find(t,n)
    if p: sh(f"input tap {p[0]} {p[1]}")
    time.sleep(wait); return p
def shot(n): open(f"out/{n}.png","wb").write(sp.run(["adb","exec-out","screencap","-p"],capture_output=True).stdout)
def back(w=2): sh("input keyevent 4"); time.sleep(w)
def swipe(): sh("input swipe 540 1800 540 600 400"); time.sleep(1.5)
def end(P):
    open("out/log.txt","w").write("LOST %s\n"%LOST+sh("logcat -d -b crash")+"\npid "+sh(f"pidof {P}"))
P="com.sheet.viewer"
try:
    print(sp.run(["adb","install","-r"]+glob.glob("app/build/outputs/apk/release/*.apk"),capture_output=True,text=True))
    sh("settings put global hide_error_dialogs 1"); sh("logcat -c")
    sp.run(["adb","push",".github/test/plan.pdf","/sdcard/Download/plan.pdf"])
    sh(f"am start -n {P}/.MainActivity"); time.sleep(25)
    for _ in range(3):
        if "responding" in dump(): tap("Close app",6,1)
    sh(f"am start -n {P}/.MainActivity"); time.sleep(4); shot("01-home")
    tap("Draw"); shot("02-draw"); tap("Colours"); shot("03-colours"); tap("Sunset",4); shot("04-sunset")
    tap("Draw"); tap("Open drawing",5); shot("05-picker"); tap("plan.pdf",7); shot("06-viewer")
    sh("input tap 540 1200"); time.sleep(1)
    for i,t in enumerate(["Pen","MEP","Sign","Text"]):
        tap(t,2,2); shot(f"{10+i}-{t}")
    back(3); back(4); shot("20-back")
    sh(f"am start -n {P}/com.calcs.app.MainActivity"); time.sleep(8); shot("21-calcs"); swipe(); shot("22-calcs2")
    tap("Unit converter",4,2) or tap("Water",4,2); shot("23-branch")
except Exception: traceback.print_exc(); shot("99-stuck")
end(P)
