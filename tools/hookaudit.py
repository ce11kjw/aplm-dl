#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Hook 目标审计：判断某个类/方法是不是「有方法体的实现」，避免把 hook 挂在接口的抽象方法上（静默失效）。

用法：
  python hookaudit.py <dex目录> <类名[:方法名,方法名...]> [类名[:方法名...]] ...

类名两种写法都行：
  com/x/featureswitches/FeatureSwitchesRepository
  Lcom/x/featureswitches/FeatureSwitchesRepository;

输出：
  IFACE/ABSTRACT/class   类形态（access_flags 0x200 接口 / 0x400 抽象类）
  has-code               方法有 code_off（hook 有效）
  NO-BODY                抽象方法（hook 挂在接口上无效，要找实现类）
  NOT FOUND              该版本没有这个方法/类
"""
import sys, glob, os, struct


def uleb(b, o):
    r = 0
    s = 0
    while True:
        x = b[o]
        o += 1
        r |= (x & 0x7f) << s
        if not (x & 0x80):
            break
        s += 7
    return r, o


def load(path):
    b = open(path, 'rb').read()
    u32 = lambda o: struct.unpack_from('<I', b, o)[0]
    u16 = lambda o: struct.unpack_from('<H', b, o)[0]
    strings = []
    for i in range(u32(56)):
        o = u32(u32(60) + i * 4)
        _, p = uleb(b, o)
        strings.append(b[p:b.index(0, p)].decode('utf-8', 'replace'))
    types = [strings[u32(u32(68) + i * 4)] for i in range(u32(64))]
    methods = []
    for i in range(u32(88)):
        o = u32(92) + i * 8
        methods.append((u16(o), u16(o + 2), u32(o + 4)))
    classes = []
    for i in range(u32(96)):
        o = u32(100) + i * 32
        classes.append((u32(o), u32(o + 4), u32(o + 8), u32(o + 24)))  # cls_idx, flags, super, data_off
    return b, strings, types, methods, classes


def walk(b, data_off):
    o = data_off
    sf, o = uleb(b, o)
    inf, o = uleb(b, o)
    dm, o = uleb(b, o)
    vm, o = uleb(b, o)
    for _ in range(sf + inf):
        _, o = uleb(b, o)
        _, o = uleb(b, o)
    out = []
    midx = 0
    for cnt in (dm, vm):
        midx = 0
        for _ in range(cnt):
            d, o = uleb(b, o)
            fl, o = uleb(b, o)
            co, o = uleb(b, o)
            midx += d
            out.append((midx, co))
    return out


def norm(name):
    name = name.strip()
    if name.startswith('L') and name.endswith(';'):
        return name
    return 'L' + name + ';'


def audit(dirp, specs):
    info = {}
    for f in sorted(glob.glob(os.path.join(dirp, 'classes*.dex'))):
        b, strings, types, methods, classes = load(f)
        for cc, fl, sup, data in classes:
            t = types[cc]
            cur = info.get(t)
            if cur is None:
                cur = {'iface': bool(fl & 0x200), 'abstract': bool(fl & 0x400),
                       'dex': os.path.basename(f), 'm': {}}
                info[t] = cur
            if data:
                for midx, co in walk(b, data):
                    c, p, n = methods[midx]
                    nm = strings[n]
                    cur['m'][nm] = cur['m'].get(nm, False) or bool(co)
    print('=' * 8, dirp)
    for spec in specs:
        if ':' in spec:
            cls, mnames = spec.split(':', 1)
            mnames = [x.strip() for x in mnames.split(',') if x.strip()]
        else:
            cls, mnames = spec, []
        t = norm(cls)
        if t not in info:
            print('  MISSING CLASS %s' % t)
            continue
        c = info[t]
        kind = 'IFACE' if c['iface'] else ('ABSTRACT' if c['abstract'] else 'class')
        short = t.split('/')[-1].rstrip(';')
        if not mnames:
            print('  %-42s %-8s %s' % (short, kind, c['dex']))
            continue
        for nm in mnames:
            if nm not in c['m']:
                print('  %-42s %-8s %-28s NOT FOUND' % (short, kind, nm))
            else:
                has = c['m'][nm]
                print('  %-42s %-8s %-28s %s' % (short, kind, nm, 'has-code' if has else 'NO-BODY'))
    return info


if __name__ == '__main__':
    if len(sys.argv) < 3:
        print(__doc__)
        sys.exit(1)
    audit(sys.argv[1], sys.argv[2:])
