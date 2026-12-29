"""Writes nokia/res/alarm.mid: a short tune in the Hijaz scale over a maqsum beat, made up for this app."""
import os, struct
T = 480  # one beat
def num(n):
    b = [n & 127]
    while n > 127:
        n >>= 7
        b.insert(0, n & 127 | 128)
    return bytes(b)
def track(events):
    out, now = b"", 0
    for at, _, e in sorted(events, key=lambda x: (x[0], x[1])):
        out += num(at - now) + e
        now = at
    return b"MTrk" + struct.pack(">I", len(out) + 4) + out + b"\0\xff\x2f\0"
def note(ev, ch, n, at, long, loud):
    ev += [(at, 1, bytes([0x90 | ch, n, loud])), (at + long - 10, 0, bytes([0x80 | ch, n, 0]))]
# D Hijaz: D Eb F# G A Bb C. Each is note, sixteenths
A = [(74,1),(75,1),(78,2),(78,1),(79,1),(78,1),(75,1),(74,2),(75,1),(74,1),(72,2),(74,2)]
B = [(81,2),(82,1),(81,1),(79,1),(78,1),(79,2),(78,1),(75,1),(78,1),(75,1),(74,4)]
C = [(86,2),(84,1),(82,1),(81,2),(82,1),(81,1),(79,1),(81,1),(79,1),(78,1),(75,2),(78,2)]
D = [(81,1),(79,1),(78,1),(75,1),(78,1),(75,1),(74,1),(72,1),(74,6),(0,2)]
tune = A + B + A + D + C + B + C + D
lead, beat = [], []
for ch, p in ((0, 111), (1, 48), (2, 104)): lead.append((0, 0, bytes([0xC0 | ch, p])))
lead.append((0, 0, b"\xff\x51\x03" + struct.pack(">I", 60000000 // 126)[1:]))
at = 0
for n, k in tune:
    if n:
        note(lead, 0, n, at, k * T // 4, 127)
        note(lead, 1, n - 12, at, k * T // 4, 100)
        note(lead, 2, n, at, k * T // 4, 105)
    at += k * T // 4
for bar in range(at // (4 * T)):
    for e, n, v in ((0,64,127),(1,62,110),(3,62,110),(4,64,127),(6,62,115)): note(beat, 9, n, bar * 4 * T + e * T // 2, T // 4, v)
    for e in range(8): note(beat, 9, 54, bar * 4 * T + e * T // 2, T // 4, 95 if e % 2 else 70)
    note(beat, 9, 39, bar * 4 * T + 3 * T, T // 4, 110)
data = b"MThd" + struct.pack(">IHHH", 6, 1, 2, T) + track(lead) + track(beat)
open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "res", "alarm.mid"), "wb").write(data)
print(len(data), "bytes,", at / T / 126 * 60, "s")
