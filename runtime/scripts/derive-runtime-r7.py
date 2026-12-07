#!/usr/bin/env python3
"""Makes runtime r7 from the exact runtime r6 package, and proves that nothing else changed.

    derive-runtime-r7.py --r6 <runtime r6 zip> --out <dir> [--keyring <debian-archive-keyring.gpg>]
    derive-runtime-r7.py --compare <r6 zip> <r7 zip> --out <dir>        (comparison only)

Nothing is rebuilt: every zip entry of r6 is copied as it is (same bytes, same date, same permissions), except:
  * lib/x86_64-linux-gnu/: the 15 files from Box64's x64lib/ are left out, and libgcc_s.so.1 gets the contents of
    the same file from Debian trixie amd64 "libgcc-s1" 14.2.0-19 (Debian snapshot of 2026-11-21, checked against the
    signed Debian index; runtime/r7/r7.env);
  * RUNTIME_VERSION and the manifest's version line: "r6-…" becomes "r7-…";
  * SHC_RUNTIME_MANIFEST: the entries (executable bits, links) of the left-out files are removed;
  * licenses/SOURCES.txt: its one line about lib/x86_64-linux-gnu/ describes the new file;
  * added: licenses/X86_64-LIBRARIES.txt (what the file is, its package, source package, SHA-256 values, licence) and
    licenses/debian/libgcc-s1-amd64.copyright (Debian's copyright file of that package, from gcc-14-base amd64).
Then r6 and r7 are compared entry by entry; any other difference stops the script (exit 1).

Also checks that the Debian libgcc_s.so.1 provides every symbol and symbol version that Wine's ntdll.so (the only
program that needs it) imports from libgcc_s.so.1, using readelf.

Writes <out>/<r7 zip>, <out>/<r7 zip>.sha256, <out>/COMPARISON.md, <out>/comparison.json, <out>/debian-inputs.json.
"""
import argparse
import hashlib
import importlib.util
import io
import json
import os
import re
import subprocess
import sys
import tarfile
import tempfile
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '..', '..'))
X64 = 'lib/x86_64-linux-gnu/'
LIBGCC = X64 + 'libgcc_s.so.1'
OLD_SOURCES_LINE = ('  lib/x86_64-linux-gnu/: x86-64 runtime libraries from Box64 x64lib/ '
                    '(GCC libraries: GPL-3.0 with GCC Runtime Library Exception)')
NEW_FILES = ('licenses/X86_64-LIBRARIES.txt', 'licenses/debian/libgcc-s1-amd64.copyright')
CHANGED = (LIBGCC, 'RUNTIME_VERSION', 'SHC_RUNTIME_MANIFEST', 'licenses/SOURCES.txt')


def sha(b):
    return hashlib.sha256(b).hexdigest()


def env_file(path):
    d = {}
    for line in open(path, encoding='utf-8'):
        m = re.match(r'^([A-Za-z0-9_]+)=(.*)$', line.strip())
        if m:
            d[m.group(1)] = m.group(2)
    return d


def collect_module():
    spec = importlib.util.spec_from_file_location('crs', os.path.join(ROOT, 'scripts/release/collect-runtime-sources.py'))
    m = importlib.util.module_from_spec(spec)
    spec.loader.exec_module(m)
    return m


def deb_members(data):
    with tempfile.NamedTemporaryFile(suffix='.deb') as t:
        t.write(data)
        t.flush()
        tar = subprocess.run(['dpkg-deb', '--fsys-tarfile', t.name], capture_output=True, check=True).stdout
    out = {}
    with tarfile.open(fileobj=io.BytesIO(tar)) as tf:
        for m in tf:
            name = m.name[2:] if m.name.startswith('./') else m.name
            if m.isfile():
                out[name] = tf.extractfile(m).read()
            elif m.issym():
                out[name] = ('symlink', m.linkname)
    return out


def elf_symbols(path):
    """(defined dynamic symbols with versions, needed symbol versions per library) via readelf."""
    syms = subprocess.run(['readelf', '-W', '--dyn-syms', path], capture_output=True, text=True, check=True).stdout
    defined, undefined = set(), set()
    for line in syms.splitlines():
        f = line.split()
        if len(f) >= 8 and f[0].endswith(':') and f[4] in ('GLOBAL', 'WEAK'):
            name = f[7]
            (undefined if f[6] == 'UND' else defined).add(name)
    vers = subprocess.run(['readelf', '-W', '-V', path], capture_output=True, text=True, check=True).stdout
    needs, cur = {}, None
    for line in vers.splitlines():
        m = re.search(r'File: (\S+)', line)
        if m:
            cur = m.group(1)
            continue
        m = re.search(r'Name: (\S+)\s+Flags', line)
        if m and cur:
            needs.setdefault(cur, set()).add(m.group(1))
    defs = set(re.findall(r'Rev: \d+\s+Flags: \S+\s+Index: \d+\s+Cnt: \d+\s+Name: (\S+)', vers))
    return defined, undefined, needs, defs


def check_libgcc_for_ntdll(r6, libgcc_bytes, report):
    """Every libgcc_s symbol version ntdll.so needs is defined by the new libgcc_s; every undefined ntdll symbol that
    the old libgcc_s defined is also defined by the new one."""
    with tempfile.TemporaryDirectory() as t:
        nt = os.path.join(t, 'ntdll.so')
        old = os.path.join(t, 'old_libgcc_s.so.1')
        new = os.path.join(t, 'new_libgcc_s.so.1')
        with zipfile.ZipFile(r6) as z:
            open(nt, 'wb').write(z.read('wine/lib/wine/x86_64-unix/ntdll.so'))
            open(old, 'wb').write(z.read(LIBGCC))
        open(new, 'wb').write(libgcc_bytes)
        hdr = subprocess.run(['readelf', '-h', new], capture_output=True, text=True, check=True).stdout
        if 'X86-64' not in hdr or 'DYN' not in hdr:
            raise SystemExit('new libgcc_s.so.1 is not an x86-64 shared object')
        soname = subprocess.run(['readelf', '-d', new], capture_output=True, text=True, check=True).stdout
        if '[libgcc_s.so.1]' not in soname:
            raise SystemExit('new libgcc_s.so.1 has another SONAME')
        _, nt_undef, nt_needs, _ = elf_symbols(nt)
        old_def, _, _, old_vers = elf_symbols(old)
        new_def, _, new_needs, new_vers = elf_symbols(new)
        want_vers = nt_needs.get('libgcc_s.so.1', set())
        missing_vers = sorted(want_vers - new_vers)
        from_libgcc = sorted(s for s in nt_undef if s.split('@')[0] in {d.split('@')[0] for d in old_def})
        new_names = {d.split('@')[0] for d in new_def}
        missing_syms = sorted(s for s in from_libgcc if s.split('@')[0] not in new_names)
        report['ntdll_needs_from_libgcc_s'] = {'versions': sorted(want_vers), 'symbols': from_libgcc,
                                               'missing_versions': missing_vers, 'missing_symbols': missing_syms}
        report['new_libgcc_s_needs'] = {k: sorted(v) for k, v in new_needs.items()}
        if missing_vers or missing_syms:
            raise SystemExit('Debian libgcc_s.so.1 lacks what ntdll.so needs: versions %s, symbols %s'
                             % (missing_vers, missing_syms))


def fetch_debian(cfg, keyring, check_sig, bases):
    crs = collect_module()
    for base in bases:
        try:
            arc = crs.Archive(base, keyring, check_sig, arch='amd64')
        except IOError as e:
            print('::warning::%s' % e, file=sys.stderr)
            continue
        out = {'archive': base, 'release_date': arc.date}
        debs = {}
        for key, pkg in (('libgcc', cfg['LIBGCC_PACKAGE']), ('copyright', cfg['COPYRIGHT_PACKAGE'])):
            p = arc.packages.get(pkg)
            if not p or p['Version'] != cfg['LIBGCC_VERSION']:
                raise SystemExit('%s %s not in %s (found %s)' % (pkg, cfg['LIBGCC_VERSION'], base, p and p['Version']))
            src = p.get('Source', pkg).split(' ')[0]
            if src != cfg['LIBGCC_SOURCE']:
                raise SystemExit('%s comes from source %s, expected %s' % (pkg, src, cfg['LIBGCC_SOURCE']))
            data = crs.fetch(base + '/' + p['Filename'])
            if sha(data) != p['SHA256']:
                raise SystemExit('%s: SHA-256 differs from the signed index' % p['Filename'])
            debs[key] = deb_members(data)
            out[key] = {'package': pkg, 'version': p['Version'], 'architecture': p['Architecture'],
                        'source': p.get('Source', pkg), 'deb': p['Filename'], 'deb_url': base + '/' + p['Filename'],
                        'deb_sha256': p['SHA256']}
        s = arc.sources.get((cfg['LIBGCC_SOURCE'], cfg['LIBGCC_VERSION']))
        if not s:
            raise SystemExit('source package %s %s not in %s' % (cfg['LIBGCC_SOURCE'], cfg['LIBGCC_VERSION'], base))
        dsc = [l.split() for l in s.get('Checksums-Sha256', '').splitlines() if l.strip().endswith('.dsc')][0]
        out['source'] = {'package': cfg['LIBGCC_SOURCE'], 'version': cfg['LIBGCC_VERSION'],
                         'dsc_url': base + '/' + s['Directory'] + '/' + dsc[2], 'dsc_sha256': dsc[0]}
        lib = debs['libgcc'].get('usr/lib/x86_64-linux-gnu/libgcc_s.so.1')
        if not isinstance(lib, bytes):
            raise SystemExit('libgcc_s.so.1 not a regular file in %s' % cfg['LIBGCC_PACKAGE'])
        cr = debs['copyright'].get('usr/share/doc/%s/copyright' % cfg['COPYRIGHT_PACKAGE'])
        if not isinstance(cr, bytes):
            raise SystemExit('copyright file not found in %s' % cfg['COPYRIGHT_PACKAGE'])
        doc = debs['libgcc'].get('usr/share/doc/%s' % cfg['LIBGCC_PACKAGE'])
        out['libgcc_doc_dir'] = 'symlink to %s' % doc[1] if isinstance(doc, tuple) else 'own directory'
        out['libgcc_s_sha256'] = sha(lib)
        out['copyright_sha256'] = sha(cr)
        return out, lib, cr
    raise SystemExit('no Debian snapshot could be read')


def rewrite_version(text, old_v, new_v):
    if old_v not in text:
        raise SystemExit('version %s not found' % old_v)
    return text.replace(old_v, new_v)


def derive(r6, out, cfg, deb, lib, cr):
    with zipfile.ZipFile(r6) as z:
        infos = z.infolist()
        old_version = z.read('RUNTIME_VERSION').decode().strip()
        if not old_version.startswith('r6-'):
            raise SystemExit('RUNTIME_VERSION is %r, expected r6-…' % old_version)
        new_version = cfg['R7_VERSION_PREFIX'] + old_version[2:]
        name = 'shc-runtime-%s.zip' % new_version
        path = os.path.join(out, name)
        stamp = z.getinfo('RUNTIME_VERSION')
        removed, manifest_removed = [], []
        with zipfile.ZipFile(path, 'w', compression=zipfile.ZIP_DEFLATED, compresslevel=9, allowZip64=True) as w:
            def put(src_info, data):
                zi = zipfile.ZipInfo(src_info.filename, date_time=src_info.date_time)
                zi.external_attr, zi.create_system, zi.compress_type = (src_info.external_attr, src_info.create_system,
                                                                       src_info.compress_type)
                w.writestr(zi, data, compress_type=src_info.compress_type, compresslevel=9)

            for info in infos:
                n = info.filename
                if n == 'SHC_RUNTIME_MANIFEST':
                    continue                                    # written last, as package_runtime.py does
                if n.startswith(X64) and not n.endswith('/') and n != LIBGCC:
                    removed.append(n)
                    continue
                data = z.read(n)
                if n == LIBGCC:
                    data = lib
                elif n == 'RUNTIME_VERSION':
                    data = (new_version + '\n').encode()
                elif n == 'licenses/SOURCES.txt':
                    t = data.decode('utf-8')
                    if t.count(OLD_SOURCES_LINE + '\n') != 1:
                        raise SystemExit('licenses/SOURCES.txt: the x64lib line was not found exactly once')
                    t = t.replace(OLD_SOURCES_LINE + '\n', (
                        '  lib/x86_64-linux-gnu/libgcc_s.so.1 (runtime %s): Debian trixie amd64 %s %s '
                        '(GPL-3.0-or-later with GCC Runtime Library Exception 3.1;\n'
                        '  source: Debian %s %s), see X86_64-LIBRARIES.txt\n')
                        % (cfg['R7_VERSION_PREFIX'], cfg['LIBGCC_PACKAGE'], cfg['LIBGCC_VERSION'],
                           cfg['LIBGCC_SOURCE'], cfg['LIBGCC_VERSION']))
                    data = t.encode('utf-8')
                put(info, data)
            for nf, data in ((NEW_FILES[0], x86_notice(cfg, deb, removed).encode('utf-8')), (NEW_FILES[1], cr)):
                zi = zipfile.ZipInfo(nf, date_time=stamp.date_time)
                zi.external_attr, zi.create_system, zi.compress_type = (0o100644 << 16), stamp.create_system, zipfile.ZIP_DEFLATED
                w.writestr(zi, data, compresslevel=9)
            lines = []
            for line in z.read('SHC_RUNTIME_MANIFEST').decode('utf-8').splitlines():
                f = line.split('\t')
                if f[0] in ('x', 'l') and f[1].startswith(X64) and f[1] != LIBGCC:
                    manifest_removed.append(line)
                    continue
                if f[0] == 'version':
                    if f[1] != old_version:
                        raise SystemExit('manifest version %s differs from RUNTIME_VERSION %s' % (f[1], old_version))
                    line = 'version\t' + new_version
                lines.append(line)
            put(z.getinfo('SHC_RUNTIME_MANIFEST'), ('\n'.join(lines) + '\n').encode('utf-8'))
    open(path + '.sha256', 'w').write('%s  %s\n' % (sha(open(path, 'rb').read()), name))
    return path, old_version, new_version, removed, manifest_removed


def x86_notice(cfg, deb, removed):
    lg, src = deb['libgcc'], deb['source']
    return '\n'.join([
        'x86-64 libraries in lib/x86_64-linux-gnu/ (runtime %s)' % cfg['R7_VERSION_PREFIX'],
        '',
        'libgcc_s.so.1',
        '  SHA-256: %s' % deb['libgcc_s_sha256'],
        '  from Debian package %s %s (%s), %s' % (lg['package'], lg['version'], lg['architecture'], lg['deb']),
        '  package SHA-256 (checked against the signed Debian index): %s' % lg['deb_sha256'],
        '  Debian archive state: %s (Release dated %s)' % (deb['archive'], deb['release_date']),
        '  licence: GPL-3.0-or-later with the GCC Runtime Library Exception 3.1, see',
        '           debian/libgcc-s1-amd64.copyright (Debian copyright file of %s %s %s)'
        % (deb['copyright']['package'], deb['copyright']['version'], deb['copyright']['architecture']),
        '  source code: Debian source package %s %s, %s' % (src['package'], src['version'], src['dsc_url']),
        '               (.dsc SHA-256 %s); the same source as the arm64 libgcc-s1 in lib/aarch64-linux-gnu/' % src['dsc_sha256'],
        '  needed by: wine/lib/wine/x86_64-unix/ntdll.so (loaded by Box64 as an x86-64 library)',
        '',
        'Runtime r6 had 15 prebuilt files here, copied from Box64 0.3.8\'s x64lib/ folder, whose exact build sources',
        'are not recorded. Runtime %s replaces libgcc_s.so.1 with the Debian file above and leaves out the other %d,'
        % (cfg['R7_VERSION_PREFIX'], len(removed)),
        'which nothing in this runtime loads: ' + ', '.join(os.path.basename(r) for r in removed) + '.',
        'Nothing else in the runtime was changed (made by runtime/scripts/derive-runtime-r7.py in the project repository).',
        ''])


def compare(r6, r7, expected_removed=None):
    res = {'identical': 0, 'identical_metadata_differs': [], 'changed': {}, 'removed': {}, 'added': {}}
    with zipfile.ZipFile(r6) as a, zipfile.ZipFile(r7) as b:
        ai = {i.filename: i for i in a.infolist()}
        bi = {i.filename: i for i in b.infolist()}
        for n, i in ai.items():
            if n not in bi:
                res['removed'][n] = sha(a.read(n)) if not n.endswith('/') else 'dir'
                continue
            da, db = a.read(n), b.read(n)
            if da != db:
                res['changed'][n] = {'r6_sha256': sha(da), 'r7_sha256': sha(db), 'r6_size': len(da), 'r7_size': len(db)}
            else:
                j = bi[n]
                if (i.date_time, i.external_attr) != (j.date_time, j.external_attr):
                    res['identical_metadata_differs'].append(n)
                res['identical'] += 1
        for n in bi:
            if n not in ai:
                res['added'][n] = sha(b.read(n))
        res['r6_entries'], res['r7_entries'] = len(ai), len(bi)
        res['r6_files'] = sum(1 for n in ai if not n.endswith('/'))
        res['r7_files'] = sum(1 for n in bi if not n.endswith('/'))
        res['r6_unpacked'] = sum(i.file_size for i in ai.values())
        res['r7_unpacked'] = sum(i.file_size for i in bi.values())
        ma = a.read('SHC_RUNTIME_MANIFEST').decode().splitlines()
        mb = b.read('SHC_RUNTIME_MANIFEST').decode().splitlines()
        res['manifest_only_r6'] = sorted(set(ma) - set(mb))
        res['manifest_only_r7'] = sorted(set(mb) - set(ma))
    res['r6_zip'] = {'name': os.path.basename(r6), 'size': os.path.getsize(r6), 'sha256': sha(open(r6, 'rb').read())}
    res['r7_zip'] = {'name': os.path.basename(r7), 'size': os.path.getsize(r7), 'sha256': sha(open(r7, 'rb').read())}
    problems = []
    if set(res['changed']) != set(CHANGED):
        problems.append('changed entries are %s, expected exactly %s' % (sorted(res['changed']), sorted(CHANGED)))
    if set(res['added']) != set(NEW_FILES):
        problems.append('added entries are %s, expected exactly %s' % (sorted(res['added']), sorted(NEW_FILES)))
    if any(not n.startswith(X64) for n in res['removed']) or LIBGCC in res['removed']:
        problems.append('removed entries outside lib/x86_64-linux-gnu/ (or libgcc_s): %s' % sorted(res['removed']))
    if expected_removed is not None and set(res['removed']) != set(expected_removed):
        problems.append('removed entries differ from the expected list')
    if res['identical_metadata_differs']:
        problems.append('identical files with other date/permissions: %s' % res['identical_metadata_differs'][:10])
    bad_manifest = [l for l in res['manifest_only_r6'] if not (l.startswith('version\t') or l.split('\t')[1].startswith(X64))]
    bad_manifest += [l for l in res['manifest_only_r7'] if not l.startswith('version\t')]
    if bad_manifest:
        problems.append('manifest changes outside lib/x86_64-linux-gnu/ and the version line: %s' % bad_manifest)
    res['problems'] = problems
    return res


def write_comparison(res, out, extra):
    json.dump(dict(res, **extra), open(os.path.join(out, 'comparison.json'), 'w'), indent=1, sort_keys=True)
    w = ['# Runtime r6 → r7: entry-by-entry comparison', '',
         '| | r6 | r7 |', '|---|---|---|',
         '| Package | `%s` | `%s` |' % (res['r6_zip']['name'], res['r7_zip']['name']),
         '| SHA-256 | `%s` | `%s` |' % (res['r6_zip']['sha256'], res['r7_zip']['sha256']),
         '| Package size | %d bytes | %d bytes |' % (res['r6_zip']['size'], res['r7_zip']['size']),
         '| Zip entries / files | %d / %d | %d / %d |' % (res['r6_entries'], res['r6_files'], res['r7_entries'], res['r7_files']),
         '| Unpacked size | %d bytes | %d bytes |' % (res['r6_unpacked'], res['r7_unpacked']),
         '', '**%d entries byte-identical** (same contents, date and permissions).' % res['identical'], '',
         '## Changed (%d)' % len(res['changed']), '', '| Entry | r6 SHA-256 | r7 SHA-256 | r6 → r7 bytes |', '|---|---|---|---|']
    for n, c in sorted(res['changed'].items()):
        w.append('| `%s` | `%s` | `%s` | %d → %d |' % (n, c['r6_sha256'], c['r7_sha256'], c['r6_size'], c['r7_size']))
    w += ['', '## Left out (%d)' % len(res['removed']), '', '| Entry | r6 SHA-256 |', '|---|---|']
    w += ['| `%s` | `%s` |' % (n, h) for n, h in sorted(res['removed'].items())]
    w += ['', '## Added (%d)' % len(res['added']), '', '| Entry | SHA-256 |', '|---|---|']
    w += ['| `%s` | `%s` |' % (n, h) for n, h in sorted(res['added'].items())]
    w += ['', '## Manifest lines', '', 'Only in r6: ' + (', '.join('`%s`' % l.replace('\t', ' ') for l in res['manifest_only_r6']) or 'none'),
          '', 'Only in r7: ' + (', '.join('`%s`' % l.replace('\t', ' ') for l in res['manifest_only_r7']) or 'none'),
          '', '## Result', '', 'PASS: no other difference' if not res['problems'] else
          'FAIL:\n' + '\n'.join('* ' + p for p in res['problems'])]
    if extra.get('debian'):
        d = extra['debian']
        w += ['', '## Debian input', '',
              '* %s %s (%s): `%s`, package SHA-256 `%s` (signed index), libgcc_s.so.1 SHA-256 `%s`'
              % (d['libgcc']['package'], d['libgcc']['version'], d['libgcc']['architecture'], d['libgcc']['deb'],
                 d['libgcc']['deb_sha256'], d['libgcc_s_sha256']),
              '* copyright from %s %s: SHA-256 `%s`' % (d['copyright']['package'], d['copyright']['version'], d['copyright_sha256']),
              '* source: %s %s, `%s` (SHA-256 `%s`)' % (d['source']['package'], d['source']['version'], d['source']['dsc_url'],
                                                     d['source']['dsc_sha256']),
              '* archive: %s (Release dated %s)' % (d['archive'], d['release_date'])]
    if extra.get('ntdll'):
        n = extra['ntdll']['ntdll_needs_from_libgcc_s']
        w += ['* Wine ntdll.so needs from libgcc_s.so.1: versions %s; symbols %s; all provided by the Debian file'
              % (', '.join(n['versions']) or 'none', ', '.join(n['symbols']) or 'none')]
    open(os.path.join(out, 'COMPARISON.md'), 'w').write('\n'.join(w) + '\n')


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--r6')
    ap.add_argument('--out', required=True)
    ap.add_argument('--compare', nargs=2, metavar=('R6', 'R7'))
    ap.add_argument('--r6-props', default=os.path.join(ROOT, 'runtime/r7/r6.properties'))
    ap.add_argument('--r7-env', default=os.path.join(ROOT, 'runtime/r7/r7.env'))
    ap.add_argument('--keyring', default='/usr/share/keyrings/debian-archive-keyring.gpg')
    ap.add_argument('--archive-base', action='append', help='tests only')
    ap.add_argument('--no-signature-check', action='store_true', help='tests only')
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)
    if a.compare:
        res = compare(*a.compare)
        write_comparison(res, a.out, {})
        print(open(os.path.join(a.out, 'COMPARISON.md')).read())
        return 1 if res['problems'] else 0
    props, cfg = env_file(a.r6_props), env_file(a.r7_env)
    data = open(a.r6, 'rb').read()
    if sha(data) != props['sha256'] or len(data) != int(props['size']):
        raise SystemExit('input is not runtime r6 (%s, %d bytes)' % (sha(data), len(data)))
    del data
    bases = a.archive_base or ['https://snapshot.debian.org/archive/debian/' + cfg['DEBIAN_SNAPSHOT']]
    deb, lib, cr = fetch_debian(cfg, a.keyring, not a.no_signature_check, bases)
    ntdll = {}
    check_libgcc_for_ntdll(a.r6, lib, ntdll)
    path, old_v, new_v, removed, manifest_removed = derive(a.r6, a.out, cfg, deb, lib, cr)
    res = compare(a.r6, path)
    json.dump(deb, open(os.path.join(a.out, 'debian-inputs.json'), 'w'), indent=1, sort_keys=True)
    write_comparison(res, a.out, {'debian': deb, 'ntdll': ntdll, 'version': [old_v, new_v]})
    print(open(os.path.join(a.out, 'COMPARISON.md')).read())
    if res['problems']:
        os.remove(path)
        return 1
    print('runtime r7: %s' % path)
    return 0


if __name__ == '__main__':
    sys.exit(main())
