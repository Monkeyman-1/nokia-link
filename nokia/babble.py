"""Writes nokia/res/babble.wav: made-up talking without any words, for the pretend call. Everything is computed here."""
import math, os, random, struct, wave
R = 11025
random.seed(6303)
VOWELS = [(730,1090,2440),(530,1840,2480),(300,2200,2900),(570,840,2410),(320,870,2240),(660,1720,2410),(440,1020,2240)]
out, phase = [], 0.0
state = [[0.0, 0.0] for _ in range(3)]
def syllable(v, f0, f1, long, hiss, loud):
    global phase
    n = int(long * R)
    for i in range(n):
        t = i / n
        pitch = f0 + (f1 - f0) * t + 9 * math.sin(2 * math.pi * 6 * i / R)
        phase = (phase + pitch / R) % 1
        source = (1 - 2 * phase) + (0.5 if phase < 0.1 else 0) + random.uniform(-.05, .05)
        if t < hiss: source = random.uniform(-1.3, 1.3)
        s = 0
        for k in range(3):  # three resonances make it a mouth
            f = v[k] * 1.18 * (0.82 + 0.18 * min(1, t * 4))
            r = math.exp(-math.pi * (80 + 50 * k) / R)
            y = source * (1 - r) + 2 * r * math.cos(2 * math.pi * f / R) * state[k][0] - r * r * state[k][1]
            state[k][1], state[k][0] = state[k][0], y
            s += y * (1, .8, .45)[k]
        out.append(s * loud * min(1, t * 9, (1 - t) * 6))
def rest(s): out.extend([0.0] * int(s * R))
# How long each bit of talking is, how it ends (up like a question, down, or a laugh), and the wait for an answer
for count, end, wait in ((5, "up", .7), (9, "down", .35), (6, "up", 1.0), (4, "laugh", .4), (11, "down", .5), (5, "up", 1.1)):
    base = random.uniform(205, 250)
    for i in range(count):
        last = i == count - 1
        if end == "laugh":
            syllable(VOWELS[0], base * 1.5 - i * 14, base * 1.25 - i * 14, .13, .3, 1)
            rest(.05)
            continue
        a = base * random.uniform(.85, 1.35)
        b = a * (1.6 if end == "up" else .65) if last else a * random.uniform(.85, 1.15)
        syllable(random.choice(VOWELS), a, b, random.uniform(.09, .17) * (1.8 if last else 1), random.choice((0, 0, .12, .2)), random.uniform(.75, 1))
        if random.random() < .3: rest(.03)
    rest(wait)
top = max(map(abs, out))
with wave.open(os.path.join(os.path.dirname(os.path.abspath(__file__)), "res", "babble.wav"), "wb") as w:
    w.setnchannels(1); w.setsampwidth(1); w.setframerate(R)
    w.writeframes(bytes(int(128 + 125 * math.tanh(2.2 * s / top) / math.tanh(2.2)) for s in out))
print(len(out) / R, "s", len(out), "bytes")
