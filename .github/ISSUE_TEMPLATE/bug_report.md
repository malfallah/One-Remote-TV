---
name: Something doesn't work
about: A feature misbehaves on your TV or stick
labels: bug
---

**What happened, and what did you expect?**

**Your devices**
- TV (brand, model, Android version):
- Stick (model, Google TV version), if any:

**The features you turned on** (the yes/no lines of your `setup.conf`; leave out addresses):

**The relay's log**, if it's about the remote (`adb -s <stick ip>:5555 shell logcat -d -s KeyRelay | tail -40`).
Remove addresses and names before posting.
