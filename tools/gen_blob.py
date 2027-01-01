import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from blob import STREAM

# emit Java int[] array from STREAM
ints = list(STREAM)
lines = []
for i in range(0, len(ints), 20):
    lines.append('        ' + ', '.join(str(x) for x in ints[i:i+20]) + ',')
body = '\n'.join(lines)
src = '''package com.coolapk.spoof;

final class AuthBlob {
    static final int[] STREAM = {
%s
    };
}
''' % body
out = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'com', 'coolapk', 'spoof', 'AuthBlob.java')
open(out, 'w').write(src)
print('written', len(ints))
