#!/usr/bin/env python3
"""Identifies, and optionally downloads, the source code of every third-party binary in runtime r6 (1.0.0 preparation).

    collect-runtime-sources.py --runtime <shc-runtime-r6-....zip> --out <dir> [--download-sources]
                               [--snapshot 20261121T140000Z ...] [--keyring <debian-archive-keyring.gpg>]

Runtime r6 is never changed: the zip is only read.

Debian part. runtime/scripts/build-userland.sh took Debian trixie arm64 packages from deb.debian.org on 2026-11-21
(Runtime components run 44911670217, 14:07 UTC) without recording their versions. This script reads the archive as it
was at that time from snapshot.debian.org (InRelease checked with the Debian archive keyring), downloads the binary
package of every candidate (the packages named by the runtime's licenses/debian/*.copyright files plus the
dependencies of the packages build-userland.sh asks for), and compares every file in it with the runtime's file at
the same place. A package counts as shipped only when at least one of its files is byte-identical in the runtime;
that also proves the version. The patched binaries (Xvfb, glibc) are listed separately. Runtime files that no package
explains are reported, so nothing is silently missed. For each shipped package the exact Debian source package
(.dsc, .orig, .debian files, SHA-256 from the signed index) is listed and, with --download-sources, downloaded.

Upstream part (--download-sources): Wine 11.0, Kron4ek's Wine-Builds scripts, the glibc tarball that was rebuilt
(pinned SHA-256), Box64 v0.3.8 and cnc-ddraw v7.0.0.0, as named in runtime/versions.env.

Writes <out>/SOURCES-MANIFEST.md and <out>/sources.json; sources go to <out>/debian/ and <out>/upstream/.
Exit status 0 when every shipped binary has a located source and every runtime file is explained, 2 otherwise
(the manifest says what is open), 1 on errors.
"""
import argparse
import gzip
import hashlib
import io
import json
import lzma
import os
import re
import subprocess
import sys
import tarfile
import tempfile
import time
import urllib.request
import zipfile

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.path.normpath(os.path.join(HERE, '..', '..'))
UA = 'shc-port-release-sources/1.0 (+https://github.com/saefalasalynbtel198-a11y/stronghold-crusader-android)'

# Runtime files that come from Debian packages, and where they sit in a Debian package.
def runtime_path(deb_path):
    p = deb_path[2:] if deb_path.startswith('./') else deb_path.lstrip('/')
    for pre in ('usr/lib/aarch64-linux-gnu/', 'lib/aarch64-linux-gnu/'):
        if p.startswith(pre):
            return 'lib/aarch64-linux-gnu/' + p[len(pre):]
    if p == 'usr/bin/Xvfb':
        return 'x11/Xvfb'
    if p in ('usr/bin/xkbcomp', 'usr/bin/xdpyinfo'):
        return 'x11/bin/' + p.rsplit('/', 1)[1]
    if p.startswith('usr/share/X11/xkb/'):
        return 'x11/share/' + p[len('usr/share/'):]
    return None

IN_SCOPE = ('lib/aarch64-linux-gnu/', 'x11/')
# Changed on purpose (documented in the runtime's licenses/): their source is the Debian/upstream source plus the
# project's patch script.
EXPECTED_MODIFIED = {
    'x11/Xvfb': 'Debian xvfb, string literals patched by runtime/scripts/patch-xvfb-paths.py',
}
NOT_FROM_DEBIAN = {
    'x11/xkbcomp': 'project wrapper script (runtime/x11/xkbcomp)',
}


def log(*a):
    print(*a, file=sys.stderr, flush=True)


def fetch(url, tries=4):
    last = None
    for i in range(tries):
        try:
            req = urllib.request.Request(url, headers={'User-Agent': UA})
            with urllib.request.urlopen(req, timeout=300) as r:
                return r.read()
        except Exception as e:  # network errors, 5xx, throttling
            last = e
            if getattr(e, 'code', None) == 404:
                break
            time.sleep(5 * (i + 1))
    raise IOError('%s: %s' % (url, last))


def sha256(b):
    return hashlib.sha256(b).hexdigest()


def deb822(text):
    for block in re.split(r'\n\s*\n', text):
        d, key = {}, None
        for line in block.splitlines():
            if not line.strip():
                continue
            if line[0] in ' \t' and key:
                d[key] += '\n' + line.strip()
            elif ':' in line:
                key, v = line.split(':', 1)
                d[key] = v.strip()
        if d:
            yield d


def dep_names(field):
    out = []
    for group in (field or '').split(','):
        alts = [re.sub(r'[\s(\[].*$', '', a.strip()).split(':')[0] for a in group.split('|')]
        alts = [a for a in alts if a]
        if alts:
            out.append(alts)
    return out


def cleartext(raw):
    """Signed text of a clearsigned InRelease (dash-escaping removed); unsigned text is returned as it is."""
    text = raw.decode('utf-8')
    if not text.startswith('-----BEGIN PGP SIGNED MESSAGE-----'):
        return text
    body = text.split('\n\n', 1)[1].split('\n-----BEGIN PGP SIGNATURE-----', 1)[0]
    return '\n'.join(l[2:] if l.startswith('- ') else l for l in body.split('\n')) + '\n'


def verify_inrelease(raw, keyring):
    """Like apt: at least one good signature by a key in the keyring and no bad one. Debian signs with several keys;
    signatures by keys the keyring does not have are ignored (gpgv then exits non-zero, which is not a failure)."""
    with tempfile.TemporaryDirectory() as t:
        src, dst = os.path.join(t, 'InRelease'), os.path.join(t, 'Release')
        open(src, 'wb').write(raw)
        r = subprocess.run(['gpgv', '--status-fd', '1', '--keyring', keyring, '--output', dst, src],
                           capture_output=True, text=True)
        status = [l.split()[1] for l in r.stdout.splitlines() if l.startswith('[GNUPG:] ') and len(l.split()) > 1]
        if 'BADSIG' in status or 'VALIDSIG' not in status:
            raise IOError('no valid signature (gpgv status: %s; %s)' % (' '.join(status), r.stderr.strip()[-300:]))
        if os.path.exists(dst) and os.path.getsize(dst) > 0:
            return open(dst, encoding='utf-8').read()     # exactly the signed text, as gpgv saw it
    return cleartext(raw)


class Archive:
    """One snapshot of Debian trixie main, one architecture (default arm64) + all, from a signed InRelease."""

    def __init__(self, base, keyring, check_signature=True, arch='arm64'):
        self.base = base.rstrip('/')
        raw = fetch(self.base + '/dists/trixie/InRelease')
        if check_signature:
            try:
                text = verify_inrelease(raw, keyring)
            except IOError as e:
                raise IOError('InRelease of %s: %s' % (self.base, e))
        else:
            text = cleartext(raw)
        rel = next(deb822(text))
        self.date = rel.get('Date', '?')
        sums = {}
        for line in rel.get('SHA256', '').splitlines():
            parts = line.split()
            if len(parts) == 3:
                sums[parts[2]] = parts[0]
        self.packages, self.provides = {}, {}
        for idx in ('main/binary-%s/Packages.xz' % arch, 'main/binary-all/Packages.xz'):
            if idx not in sums:
                continue
            data = fetch(self.base + '/dists/trixie/' + idx)
            if sha256(data) != sums[idx]:
                raise IOError('%s: SHA-256 differs from InRelease' % idx)
            for p in deb822(lzma.decompress(data).decode('utf-8', 'replace')):
                if p.get('Architecture') in (arch, 'all'):
                    self.packages.setdefault(p['Package'], p)
                    for prov in dep_names(p.get('Provides')):
                        self.provides.setdefault(prov[0], []).append(p['Package'])
        idx = 'main/source/Sources.xz'
        data = fetch(self.base + '/dists/trixie/' + idx)
        if sha256(data) != sums.get(idx):
            raise IOError('%s: SHA-256 differs from InRelease' % idx)
        self.sources = {}
        for s in deb822(lzma.decompress(data).decode('utf-8', 'replace')):
            self.sources[(s['Package'], s['Version'])] = s
        log('archive %s (Release date %s): %d binary, %d source packages'
            % (self.base, self.date, len(self.packages), len(self.sources)))

    def resolve(self, name):
        if name in self.packages:
            return name
        prov = self.provides.get(name)
        return prov[0] if prov else None


def read_runtime(path):
    files, hints, other = {}, set(), {'x86_64': {}, 'licenses': [], 'wine_licence_files': []}
    with zipfile.ZipFile(path) as z:
        for info in z.infolist():
            n = info.filename
            if n.endswith('/'):
                continue
            m = re.match(r'licenses/debian/(.+)\.copyright$', n)
            if m:
                hints.add(m.group(1))
            if n.startswith('licenses/') and not n.startswith('licenses/debian/'):
                other['licenses'].append(n)
            if re.match(r'wine/(LICENSE|COPYING|AUTHORS|README)', n):
                other['wine_licence_files'].append(n)
            if n.startswith('lib/x86_64-linux-gnu/'):
                other['x86_64'][n] = sha256(z.read(info))
            if n.startswith(IN_SCOPE):
                h = hashlib.sha256()
                with z.open(info) as f:
                    for chunk in iter(lambda: f.read(1 << 20), b''):
                        h.update(chunk)
                files[n] = h.hexdigest()
    return files, hints, other


def requested_packages():
    text = open(os.path.join(ROOT, 'runtime/scripts/build-userland.sh'), encoding='utf-8').read()
    block = re.search(r'^packages=\((.*?)^\)', text, re.S | re.M).group(1)
    return [w for line in block.splitlines() for w in line.split('#')[0].split()]


def versions_env():
    env = {}
    path = os.environ.get('SHC_VERSIONS_ENV') or os.path.join(ROOT, 'runtime/versions.env')   # override: tests
    for line in open(path, encoding='utf-8'):
        m = re.match(r'^([A-Z0-9_]+)=(.*)$', line.strip())
        if m:
            env[m.group(1)] = m.group(2)
    return env


def deb_files(data):
    """Regular files of a .deb: {path: sha256}."""
    with tempfile.NamedTemporaryFile(suffix='.deb') as t:
        t.write(data)
        t.flush()
        tar = subprocess.run(['dpkg-deb', '--fsys-tarfile', t.name], capture_output=True, check=True).stdout
    out = {}
    with tarfile.open(fileobj=io.BytesIO(tar)) as tf:
        for m in tf:
            if m.isfile():
                out[m.name] = sha256(tf.extractfile(m).read())
    return out


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument('--runtime', required=True)
    ap.add_argument('--out', required=True)
    ap.add_argument('--download-sources', action='store_true')
    ap.add_argument('--snapshot', action='append',
                    help='snapshot.debian.org timestamp(s), tried in order (default: around the runtime build)')
    ap.add_argument('--archive-base', action='append', help='full archive base URL(s) instead of snapshots (tests)')
    ap.add_argument('--upstream-base', help='replaces the upstream download hosts (tests)')
    ap.add_argument('--keyring', default='/usr/share/keyrings/debian-archive-keyring.gpg')
    ap.add_argument('--no-signature-check', action='store_true', help='tests only')
    ap.add_argument('--x86-64-packages', default='',
                    help='Debian amd64 packages that lib/x86_64-linux-gnu/ files must come from (runtime r7: libgcc-s1); '
                         'when given, every file there must be byte-identical to a file of one of them')
    a = ap.parse_args()
    os.makedirs(a.out, exist_ok=True)

    files, hints, other = read_runtime(a.runtime)
    log('runtime: %d files in scope, %d Debian copyright files' % (len(files), len(hints)))
    bases = a.archive_base or ['https://snapshot.debian.org/archive/debian/%s' % ts
                               for ts in (a.snapshot or ['20261121T140000Z', '20261121T200000Z', '20261120T200000Z'])]
    archives = []
    for b in bases:
        try:
            archives.append(Archive(b, a.keyring, not a.no_signature_check))
        except IOError as e:
            log('::warning::%s' % e)
    if not archives:
        log('::error::no Debian archive snapshot could be read')
        return 1

    # Candidates: copyright-file names + dependency closure of the requested packages (first archive).
    first = archives[0]
    todo = [p for p in requested_packages()] + sorted(hints)
    cand, seen = [], set()
    while todo:
        n = first.resolve(todo.pop(0)) or None
        if not n or n in seen:
            continue
        seen.add(n)
        cand.append(n)
        p = first.packages[n]
        for alts in dep_names(p.get('Depends')) + dep_names(p.get('Pre-Depends')):
            for alt in alts:
                r = first.resolve(alt)
                if r:
                    todo.append(r)
                    break
    log('candidate packages: %d' % len(cand))

    claimed = {}           # runtime path -> package
    pkgs = {}
    for name in sorted(cand):
        best = None
        for arch in archives:
            p = arch.packages.get(name)
            if not p:
                continue
            data = fetch(arch.base + '/' + p['Filename'])
            if sha256(data) != p['SHA256']:
                raise IOError('%s: .deb SHA-256 differs from the signed index' % p['Filename'])
            same, changed, absent = [], [], 0
            for path, h in deb_files(data).items():
                rp = runtime_path(path)
                if rp is None or rp not in files:
                    absent += 1
                elif files[rp] == h:
                    same.append(rp)
                else:
                    changed.append(rp)
            res = {'package': name, 'version': p['Version'], 'archive': arch.base, 'identical': sorted(same),
                   'changed': sorted(changed), 'not_in_runtime': absent,
                   'source': p.get('Source', name)}
            if best is None or len(same) > len(best['identical']):
                best = res
            if same and not changed:
                break       # exact match in this snapshot
        if best is None:
            log('::warning::%s not in any archive snapshot' % name)
            continue
        pkgs[name] = best
        for rp in best['identical'] + best['changed']:
            claimed.setdefault(rp, name)

    problems = []
    x86_shipped = {}
    if a.x86_64_packages:
        x_archives = []
        for arch_obj in archives:
            try:
                x_archives.append(Archive(arch_obj.base, a.keyring, not a.no_signature_check, arch='amd64'))
            except IOError as e:
                log('::warning::%s' % e)
        for name in a.x86_64_packages.split(','):
            for xa in x_archives:
                p = xa.packages.get(name)
                if not p:
                    continue
                data = fetch(xa.base + '/' + p['Filename'])
                if sha256(data) != p['SHA256']:
                    raise IOError('%s: .deb SHA-256 differs from the signed index' % p['Filename'])
                same = []
                for path, h in deb_files(data).items():
                    q = path[2:] if path.startswith('./') else path
                    if q.startswith('usr/lib/x86_64-linux-gnu/'):
                        rp = 'lib/x86_64-linux-gnu/' + q[len('usr/lib/x86_64-linux-gnu/'):]
                        if other['x86_64'].get(rp) == h:
                            same.append(rp)
                if same:
                    x86_shipped[name + ':amd64'] = {'package': name + ':amd64', 'version': p['Version'], 'archive': xa.base,
                                                    'identical': sorted(same), 'changed': [], 'not_in_runtime': 0,
                                                    'source': p.get('Source', name)}
                    break
        explained = {rp for r in x86_shipped.values() for rp in r['identical']}
        for rp in sorted(other['x86_64']):
            if rp not in explained:
                problems.append('%s: not identical to a file of the Debian amd64 package(s) %s' % (rp, a.x86_64_packages))
    shipped = {n: r for n, r in pkgs.items() if r['identical'] or (r['changed'] and set(r['changed']) <= set(EXPECTED_MODIFIED))}
    shipped.update(x86_shipped)
    replaced = {}
    for n, r in pkgs.items():
        for rp in r['changed']:
            if rp in EXPECTED_MODIFIED:
                continue
            if n == 'libc6':
                replaced[rp] = 'glibc rebuilt by the project (runtime/glibc-android, see licenses/SOURCES.txt)'
            else:
                problems.append('%s from %s differs from the Debian package and is not a documented change' % (rp, n))
    unexplained = sorted(rp for rp in files if rp not in claimed and rp not in NOT_FROM_DEBIAN and rp not in replaced)
    # Files the project's glibc build added that libc6 does not have under the same name.
    glibc_like = [rp for rp in unexplained if re.match(r'lib/aarch64-linux-gnu/(ld\.so$|ld-linux-aarch64|lib(c|m|dl|pthread|rt|'
                  r'resolv|nss_\w+|anl|util|BrokenLocale|mvec|thread_db|c_malloc_debug|memusage|pcprofile|nsl)\b)', rp)]
    for rp in glibc_like:
        replaced[rp] = 'glibc rebuilt by the project (no Debian file of this name)'
    unexplained = [rp for rp in unexplained if rp not in replaced]
    for rp in unexplained:
        problems.append('%s: no Debian package of the snapshot explains this runtime file' % rp)

    # Debian source packages of the shipped binaries.
    src_needed = {}
    for n, r in shipped.items():
        m = re.match(r'^(\S+)(?: \((.+)\))?$', r['source'])
        sname, sver = m.group(1), m.group(2) or r['version']
        src_needed.setdefault((sname, sver), []).append(n)
    sources = []
    for (sname, sver), bins in sorted(src_needed.items()):
        entry = {'source': sname, 'version': sver, 'binaries': sorted(bins), 'files': []}
        s = None
        for arch in archives:
            s = arch.sources.get((sname, sver))
            if s:
                break
        if not s:
            problems.append('source package %s %s (for %s) not found in the snapshot' % (sname, sver, ', '.join(bins)))
            sources.append(entry)
            continue
        for line in s.get('Checksums-Sha256', '').splitlines():
            parts = line.split()
            if len(parts) == 3:
                entry['files'].append({'name': parts[2], 'size': int(parts[1]), 'sha256': parts[0],
                                       'url': arch.base + '/' + s['Directory'] + '/' + parts[2]})
        if a.download_sources:
            d = os.path.join(a.out, 'debian', '%s_%s' % (sname, sver.replace(':', '%3a')))
            os.makedirs(d, exist_ok=True)
            for f in entry['files']:
                data = fetch(f['url'])
                if sha256(data) != f['sha256']:
                    raise IOError('%s: SHA-256 differs from the signed Sources index' % f['url'])
                open(os.path.join(d, f['name']), 'wb').write(data)
        sources.append(entry)

    # Upstream sources (not Debian).
    env = versions_env()
    up = [
        ('Wine %s (LGPL-2.1-or-later), upstream source of the Kron4ek build' % env['WINE_VERSION'],
         'https://dl.winehq.org/wine/source/%s/wine-%s.tar.xz' % (env['WINE_VERSION'], env['WINE_VERSION']), None),
        ('Kron4ek Wine-Builds scripts, tag %s (how the Wine binaries were built)' % env['WINE_VERSION'],
         'https://codeload.github.com/Kron4ek/Wine-Builds/tar.gz/refs/tags/%s' % env['WINE_VERSION'], None),
        ('glibc %s (LGPL-2.1-or-later), the tarball that was rebuilt with runtime/glibc-android/android-seccomp.patch'
         % env['GLIBC_VERSION'], env['GLIBC_SRC_URL'], env['GLIBC_SRC_SHA256']),
        ('Box64 %s (MIT)' % env['BOX64_REF'],
         'https://codeload.github.com/ptitSeb/box64/tar.gz/refs/tags/%s' % env['BOX64_REF'], None),
        ('cnc-ddraw %s (MIT)' % env['CNC_DDRAW_TAG'],
         'https://codeload.github.com/FunkyFr3sh/cnc-ddraw/tar.gz/refs/tags/%s' % env['CNC_DDRAW_TAG'], None),
    ]
    upstream = []
    for what, url, pin in up:
        fname = url.rsplit('/', 1)[1]
        if 'codeload.github.com' in url:
            fname = '%s-%s.tar.gz' % (url.split('/')[4], url.rsplit('/', 1)[1])
        item = {'what': what, 'url': url, 'file': fname, 'sha256': None, 'pinned_sha256': pin}
        if a.download_sources:
            src_url = url if not a.upstream_base else a.upstream_base.rstrip('/') + '/' + fname
            try:
                data = fetch(src_url)
                item['sha256'] = sha256(data)
                if pin and item['sha256'] != pin:
                    problems.append('%s: SHA-256 %s differs from the pinned %s' % (fname, item['sha256'], pin))
                else:
                    os.makedirs(os.path.join(a.out, 'upstream'), exist_ok=True)
                    open(os.path.join(a.out, 'upstream', fname), 'wb').write(data)
            except IOError as e:
                problems.append('could not download %s: %s' % (url, e))
        upstream.append(item)

    result = {'runtime': os.path.basename(a.runtime), 'runtime_sha256': None, 'archives': [x.base for x in archives],
              'shipped': shipped, 'replaced_by_project_build': replaced, 'expected_modified': EXPECTED_MODIFIED,
              'not_shipped': sorted(n for n in pkgs if n not in shipped), 'sources': sources,
              'upstream': upstream, 'problems': problems, 'complete': not problems,
              'x86_64_libraries': other['x86_64'], 'runtime_licence_files': sorted(other['licenses']),
              'wine_licence_files': sorted(other['wine_licence_files'])}
    h = hashlib.sha256()
    with open(a.runtime, 'rb') as f:
        for chunk in iter(lambda: f.read(1 << 20), b''):
            h.update(chunk)
    result['runtime_sha256'] = h.hexdigest()
    json.dump(result, open(os.path.join(a.out, 'sources.json'), 'w'), indent=1, sort_keys=True)

    w = []
    w.append('# Source code of the third-party components in runtime r6\n')
    w.append('Runtime package: `%s`, SHA-256 `%s`.\n' % (result['runtime'], result['runtime_sha256']))
    w.append('Generated by `scripts/release/collect-runtime-sources.py`. Debian archive state: %s.\n'
             % ', '.join(result['archives']))
    w.append('Status: **%s**\n' % ('complete' if result['complete'] else 'INCOMPLETE, see Open items'))
    w.append('## Debian trixie arm64 packages shipped in the runtime\n')
    w.append('A package is listed when at least one of its files is byte-identical in the runtime (this also proves '
             'the version).\n')
    w.append('| Binary package | Version | Files identical in the runtime | Source package |')
    w.append('|---|---|---|---|')
    for n, r in sorted(shipped.items()):
        w.append('| %s | %s | %d%s | %s |' % (n, r['version'], len(r['identical']),
                 ' (+ %d patched)' % len(r['changed']) if r['changed'] else '', r['source']))
    w.append('\n## Debian source packages (exact files)\n')
    w.append('| Source package | Version | For | File | SHA-256 |')
    w.append('|---|---|---|---|---|')
    for s in sources:
        for f in s['files'] or [{'name': 'NOT FOUND', 'sha256': ''}]:
            w.append('| %s | %s | %s | %s | `%s` |' % (s['source'], s['version'], ', '.join(s['binaries']),
                     f['name'], f['sha256']))
    w.append('\n## Patched or rebuilt binaries\n')
    for rp, why in sorted(EXPECTED_MODIFIED.items()):
        w.append('* `%s`: %s' % (rp, why))
    w.append('* %d glibc files in `lib/aarch64-linux-gnu/`: glibc %s rebuilt from source with '
             '`runtime/glibc-android/android-seccomp.patch` (build: `runtime/scripts/build-glibc.sh`)'
             % (len(replaced), env['GLIBC_VERSION']))
    w.append('\n## Upstream sources\n')
    w.append('| Component | Download | SHA-256 |')
    w.append('|---|---|---|')
    for u in upstream:
        w.append('| %s | %s | %s |' % (u['what'], u['url'],
                 '`%s`' % u['sha256'] if u['sha256'] else ('pinned `%s`' % u['pinned_sha256'] if u['pinned_sha256'] else 'not downloaded')))
    w.append('\nThe project\'s own build scripts and patches (`runtime/`, `scripts/`) are part of the repository '
             'source archive of the same release tag.\n')
    w.append('## Debian packages that were candidates but are not in the runtime\n')
    w.append(', '.join(result['not_shipped']) or 'none')
    w.append('\n## x86-64 libraries in `lib/x86_64-linux-gnu/`\n')
    if x86_shipped:
        w.append('Each file is byte-identical to the Debian amd64 package listed in the package table above (%s).\n'
                 % ', '.join(sorted(x86_shipped)))
    else:
        w.append('Not checked against Debian packages (runtime r6: prebuilt files from Box64\'s x64lib/, exact build '
                 'sources not recorded; see docs/SOURCE_CODE_AVAILABILITY.md).\n')
    w.append('| File | SHA-256 |')
    w.append('|---|---|')
    for n, h in sorted(other['x86_64'].items()):
        w.append('| `%s` | `%s` |' % (n, h))
    w.append('\n## Licence files inside the runtime package\n')
    w.append(', '.join('`%s`' % n for n in sorted(other['licenses'])) or 'none')
    w.append('\nWine licence/readme files in the runtime: ' + (', '.join('`%s`' % n for n in sorted(other['wine_licence_files'])) or 'none'))
    w.append('\n## Open items\n')
    w.extend('* ' + p for p in problems) if problems else w.append('none')
    open(os.path.join(a.out, 'SOURCES-MANIFEST.md'), 'w').write('\n'.join(w) + '\n')
    log('shipped Debian packages: %d, source packages: %d, problems: %d' % (len(shipped), len(sources), len(problems)))
    for p in problems:
        log('::warning::' + p)
    return 0 if not problems else 2


if __name__ == '__main__':
    sys.exit(main())
