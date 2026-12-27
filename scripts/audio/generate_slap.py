"""合成原创单声道掌击音源，不使用采样或第三方音频。

用法： python generate_slap.py output.wav
编码命令： ffmpeg -i output.wav -c:a libvorbis -q:a 5 slap.ogg
"""
import math
import random
import struct
import sys
import wave

rate = 48000
rng = random.Random(9222026)
samples = []
previous_noise = 0.0
for i in range(int(rate * 0.16)):
    t = i / rate
    noise = rng.uniform(-1, 1)
    bright_noise = noise - previous_noise * 0.74
    previous_noise = noise
    attack = min(1.0, t / 0.0007)

    contact = math.exp(-t / 0.010) + (0.23 * math.exp(-(t - 0.006) / 0.019) if t >= 0.006 else 0)
    crack = bright_noise * contact * 0.76
    body = (math.sin(2 * math.pi * 280 * t) * 0.34
            + math.sin(2 * math.pi * 730 * t) * 0.12) * math.exp(-t / 0.018)
    air = noise * 0.09 * math.exp(-t / 0.029)
    tail_fade = min(1.0, (0.16 - t) / 0.012)
    samples.append((crack + body + air) * attack * tail_fade)
mean = sum(samples) / len(samples)
samples = [v - mean for v in samples]
gain = 0.88 / max(abs(v) for v in samples)
with wave.open(sys.argv[1], "wb") as output:
    output.setnchannels(1)
    output.setsampwidth(2)
    output.setframerate(rate)
    output.writeframes(b"".join(struct.pack("<h", round(v * gain * 32767)) for v in samples))
