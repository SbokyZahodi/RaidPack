import struct

TAG_END = 0
TAG_BYTE = 1
TAG_SHORT = 2
TAG_INT = 3
TAG_LONG = 4
TAG_FLOAT = 5
TAG_DOUBLE = 6
TAG_BYTEARRAY = 7
TAG_STRING = 8
TAG_LIST = 9
TAG_COMPOUND = 10
TAG_INTARRAY = 11
TAG_LONGARRAY = 12

# Compound: dict name -> (tag_type, value)
# List: (elem_type, [values])
# Scalars: python ints/floats
# ByteArray: bytearray / bytes ; IntArray: list[int] ; LongArray: list[int]


class Reader:
    __slots__ = ('d', 'i')

    def __init__(self, data):
        self.d = data
        self.i = 0

    def _u1(self):
        v = self.d[self.i]
        self.i += 1
        return v

    def _i2(self):
        v = struct.unpack_from('>h', self.d, self.i)[0]
        self.i += 2
        return v

    def _i4(self):
        v = struct.unpack_from('>i', self.d, self.i)[0]
        self.i += 4
        return v

    def _i8(self):
        v = struct.unpack_from('>q', self.d, self.i)[0]
        self.i += 8
        return v

    def _s(self, n):
        v = self.d[self.i:self.i + n]
        self.i += n
        return v.decode('utf-8', 'replace')

    def _buf(self, n):
        v = self.d[self.i:self.i + n]
        self.i += n
        return v

    def _payload(self, t):
        if t == TAG_BYTE:
            return self._u1()
        if t == TAG_SHORT:
            return self._i2()
        if t == TAG_INT:
            return self._i4()
        if t == TAG_LONG:
            return self._i8()
        if t == TAG_FLOAT:
            v = struct.unpack_from('>f', self.d, self.i)[0]
            self.i += 4
            return v
        if t == TAG_DOUBLE:
            v = struct.unpack_from('>d', self.d, self.i)[0]
            self.i += 8
            return v
        if t == TAG_BYTEARRAY:
            n = self._i4()
            return self._buf(n)
        if t == TAG_STRING:
            n = self._i2()
            return self._s(n)
        if t == TAG_LIST:
            et = self._u1()
            n = self._i4()
            if et == TAG_END and n > 0:
                raise ValueError('bad list')
            return (et, [self._payload(et) for _ in range(n)])
        if t == TAG_COMPOUND:
            out = {}
            while True:
                tt = self._u1()
                if tt == TAG_END:
                    break
                n = self._i2()
                name = self._s(n)
                out[name] = (tt, self._payload(tt))
            return out
        if t == TAG_INTARRAY:
            n = self._i4()
            v = list(struct.unpack_from('>%di' % n, self.d, self.i)) if n else []
            self.i += 4 * n
            return v
        if t == TAG_LONGARRAY:
            n = self._i4()
            vals = struct.unpack_from('>%dq' % n, self.d, self.i) if n else ()
            self.i += 8 * n
            return list(vals)
        raise ValueError('bad tag %d' % t)


def read_nbt(data):
    """Parse full NBT file (tag 10 root). Returns (root_name, compound_dict)."""
    r = Reader(data)
    t = r._u1()
    if t != TAG_COMPOUND:
        raise ValueError('root not compound')
    n = r._i2()
    name = r._s(n)
    return name, r._payload(TAG_COMPOUND)


class Writer:
    def __init__(self):
        self.b = bytearray()

    def _s(self, s):
        e = s.encode('utf-8')
        self.b += struct.pack('>H', len(e)) + e

    def _payload(self, t, v):
        if t == TAG_BYTE:
            self.b.append(v & 0xFF)
        elif t == TAG_SHORT:
            self.b += struct.pack('>h', v)
        elif t == TAG_INT:
            self.b += struct.pack('>i', v)
        elif t == TAG_LONG:
            self.b += struct.pack('>q', v)
        elif t == TAG_FLOAT:
            self.b += struct.pack('>f', v)
        elif t == TAG_DOUBLE:
            self.b += struct.pack('>d', v)
        elif t == TAG_BYTEARRAY:
            self.b += struct.pack('>i', len(v)) + bytes(v)
        elif t == TAG_STRING:
            self._s(v)
        elif t == TAG_LIST:
            et, items = v
            self.b += struct.pack('>Bi', et, len(items))
            for it in items:
                self._payload(et, it)
        elif t == TAG_COMPOUND:
            for name, (tt, vv) in v.items():
                self.b.append(tt)
                self._s(name)
                self._payload(tt, vv)
            self.b.append(TAG_END)
        elif t == TAG_INTARRAY:
            self.b += struct.pack('>i', len(v))
            if v:
                self.b += struct.pack('>%di' % len(v), *v)
        elif t == TAG_LONGARRAY:
            self.b += struct.pack('>i', len(v))
            if v:
                self.b += struct.pack('>%dq' % len(v), *v)
        else:
            raise ValueError('bad tag %d' % t)


def write_nbt(root_name, compound):
    w = Writer()
    w.b.append(TAG_COMPOUND)
    w._s(root_name)
    w._payload(TAG_COMPOUND, compound)
    return bytes(w.b)


# ---- helpers over parsed structures ----

def get(compound, key, default=None):
    pair = compound.get(key)
    return pair[1] if pair else default


def get_list(compound, key, default=None):
    pair = compound.get(key)
    if not pair:
        return default if default is not None else []
    val = pair[1]
    if isinstance(val, tuple) and len(val) == 2 and isinstance(val[1], list):
        return val[1]
    return val if isinstance(val, list) else (default if default is not None else [])


def set_value(compound, key, tag_type, value):
    compound[key] = (tag_type, value)


def nibget(arr, i):
    return (arr[i >> 1] >> ((i & 1) * 4)) & 0xF


def nibset(arr, i, v):
    if i & 1:
        arr[i >> 1] = (arr[i >> 1] & 0x0F) | ((v & 0xF) << 4)
    else:
        arr[i >> 1] = (arr[i >> 1] & 0xF0) | (v & 0xF)
