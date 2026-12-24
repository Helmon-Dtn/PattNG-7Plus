# -*- coding: utf-8 -*-
"""android7/9 surgery — PattNG 2.4.7-P85 universal: convert ENCODED RELR ->
classic REL/RELA for ALL ABIs AND REMOVE the RELR tags from the dynamic array
(absent tags work on Android 7 — old linker ignores them — and Android 9 — new
linker has no DT_RELRENT to validate, avoiding "invalid DT_RELRENT: 0").

Pristine sources:
  libgojni.so               <- AAR libv2ray.aar v26.12.23 (P83's AndroidLibXrayLite)
  libaether.so              <- official PattNG 2.4.7-P85 universal APK
  libhev-socks5-tunnel.so   <- proven P76 post-surgery copies (carried forward)
  libhevsockstun.so         <- official PattNG 2.4.5-P80 universal APK
  libpsiphon-tunnel-core.so / liblyrebird.so — fully static ET_EXEC, no
  PT_DYNAMIC: copied verbatim by the extraction step, untouched here.

Shim: libcompat_api.so (exports android_get_device_api_level + getrandom).
gojni/aether get: DT_NEEDED insert at index 0 (or kept if already present) +
versym demote — NEW POLICY: demote EVERY versym > 1 to 1 (global unversioned),
plain lookups hit the shim/system exports on both linkers. Verneed vn_files
(libdl/libc/libm) are all already in DT_NEEDED, so bionic 9 verneed check and
bionic 7 DT_NEEDED check both pass.

Idempotent: restores pristine first, every run.
"""
import struct, os, zipfile, shutil, io
import lief

P79APK = r"D:\Kit-Update\source\PattNG_2.4.7-P85_universal_official.apk"
AAR = r"D:\Kit-Update\tools\libv2ray-v26.12.23.aar"
P76LIBS = r"D:\Kit-Update\android7-hybrid\github\repo\V2rayNG\app\libs"
LIBS = r"D:\Kit-Update\android7-hybrid\github\repo\V2rayNG\app\libs"
PAGE = 0x1000
SHIM_NAME = "libcompat.so"
SHIM_BYTES = SHIM_NAME.encode() + b"\x00"

ABI_CFG = {
    "arm64-v8a":   dict(is64=True,  rel=True,  rel_type=1027),
    "x86_64":      dict(is64=True,  rel=True,  rel_type=8),
    "armeabi-v7a": dict(is64=False, rel=True,  rel_type=23),   # R_ARM_RELATIVE
    "x86":         dict(is64=False, rel=True,  rel_type=8),    # R_386_RELATIVE
}
NEED_SHIM = {"libgojni.so", "libaether.so"}
# P76-proven minimal demote list: versioned imports resolve fine on bionic 7/9
# against verdef-less providers, so only the truly-missing-on-7 symbols demote.
VERSYM_DEMOTE = {
    "libgojni.so":  ["android_get_device_api_level"],
    "libaether.so": ["getrandom"],
}
# pristine source per lib:
#   ("aar", None)  reads jni/<abi>/libgojni.so from the AAR (v26.12.23)
#   ("apk", n)     reads lib/<abi>/<n> from the official P83 APK
#   ("p76", None)  copies the ALREADY-SURGERIED, device-proven P76 lib as-is
# hev-socks5-tunnel/hevsockstun: P79 upstream rebuilt them with a newer NDK and
# they gained __tls_get_addr@LIBC_Q imports and 100+ versioned symbols; their C
# export set (567 symbols) is IDENTICAL to P76, so the proven P76 post-surgery
# copies are used verbatim — zero new risk.
PRISTINE = {
    "libgojni.so":             ("aar", None),
    "libaether.so":            ("apk", "libaether.so"),
    "libhev-socks5-tunnel.so": ("p76", None),
    "libhevsockstun.so":       ("p76", None),
}

def align_up(v, a):
    return (v + a - 1) & ~(a - 1)

class Elf:
    def __init__(self, d, is64):
        self.d = bytearray(d); self.is64 = is64
        if is64:
            self.e_phoff, = struct.unpack_from("<Q", d, 0x20)
            self.e_shoff, = struct.unpack_from("<Q", d, 0x28)
            self.e_phentsize, self.e_phnum = struct.unpack_from("<HH", d, 0x36)
            self.e_shentsize, self.e_shnum, self.e_shstrndx = struct.unpack_from("<HHH", d, 0x3A)
            self.phfmt, self.secfmt, self.dynfmt = "<IIQQQQQQ", "<IIQQQQIIQQ", "<QQ"
            self.phsize, self.dynsize = 56, 16
            self.F = dict(off=2, vaddr=3, filesz=5, memsz=6)   # phdr field idx
        else:
            self.e_phoff, = struct.unpack_from("<I", d, 0x1C)
            self.e_shoff, = struct.unpack_from("<I", d, 0x20)
            self.e_phentsize, self.e_phnum = struct.unpack_from("<HH", d, 0x2A)
            self.e_shentsize, self.e_shnum, self.e_shstrndx = struct.unpack_from("<HHH", d, 0x2E)
            self.phfmt, self.secfmt, self.dynfmt = "<IIIIIIII", "<IIIIIIIIII", "<II"
            self.phsize, self.dynsize = 32, 8
            self.F = dict(off=1, vaddr=2, filesz=4, memsz=5)   # ELF32 phdr order
        self.phs = [list(struct.unpack_from(self.phfmt, d, self.e_phoff + i * self.e_phentsize))
                    for i in range(self.e_phnum)]
        self.secs = [struct.unpack_from(self.secfmt, d, self.e_shoff + i * self.e_shentsize)
                     for i in range(self.e_shnum)]
        shs = self.secs[self.e_shstrndx]
        self.names = []
        for s in self.secs:
            end = d.index(b"\x00", shs[4] + s[0])
            self.names.append(d[shs[4] + s[0]:end].decode("latin1"))

    def vaddr_to_off(self, vaddr):
        F = self.F
        for ph in self.phs:
            if ph[0] != 1:
                continue
            if ph[F["vaddr"]] <= vaddr < ph[F["vaddr"]] + ph[F["filesz"]]:
                return ph[F["off"]] + (vaddr - ph[F["vaddr"]])
        return None

    def section(self, name):
        return self.secs[self.names.index(name)]

    def dynamic_entries(self):
        F = self.F
        dp = next(ph for ph in self.phs if ph[0] == 2)
        out = []
        for i in range(dp[F["filesz"]] // self.dynsize):
            t, v = struct.unpack_from(self.dynfmt, self.d, dp[F["off"]] + i * self.dynsize)
            if t == 0:
                out.append([0, 0]); break
            out.append([t, v])
        return out

def find_safe_string(e, entries):
    """DEFINED symbol's name (>=16 chars) whose first 17 bytes can be overwritten
    with 'libcompat_api.so\\0' without touching any other referenced string."""
    d = e.d
    st = e.section(".dynstr")[4]
    symtab = e.section(".dynsym")
    ranges, defents = [], []
    n_sym = symtab[5] // (24 if e.is64 else 16)
    for i in range(n_sym):
        if e.is64:
            st_name, st_info, st_other, st_shndx = struct.unpack_from("<IBBH", d, symtab[4] + i * 24)
        else:
            st_name, st_info, st_other, st_shndx = struct.unpack_from("<IBBH", d, symtab[4] + i * 16)
        if st_name == 0:
            continue
        end = d.index(b"\x00", st + st_name)
        ranges.append((st + st_name, end))
        if st_shndx != 0:
            defents.append((st + st_name, end))
    for t, v in entries:
        if t in (1, 14):
            end = d.index(b"\x00", st + v)
            ranges.append((st + v, end))
    verneed_vaddr = next((v for t, v in entries if t == 0x6ffffffe), None)
    if verneed_vaddr is not None:
        vo = e.vaddr_to_off(verneed_vaddr)
        cnt = next(v for t, v in entries if t == 0x6fffffff)
        pos = vo
        for _ in range(cnt):
            vn_version, vn_cnt, vn_file, vn_aux, vn_next = struct.unpack_from("<HHIII", d, pos)
            end = d.index(b"\x00", st + vn_file)
            ranges.append((st + vn_file, end))
            aux = pos + vn_aux
            for _ in range(vn_cnt):
                vna_hash, vna_flags, vna_other, vna_name, vna_next = struct.unpack_from("<IHHII", d, aux)
                end = d.index(b"\x00", st + vna_name)
                ranges.append((st + vna_name, end))
                if vna_next == 0: break
                aux += vna_next
            if vn_next == 0: break
            pos += vn_next
    for (s, en) in defents:
        if en - s < 16:
            continue
        span = (s, s + 17)
        ok = True
        for (s2, e2) in ranges:
            if (s2, e2) == (s, en):
                continue
            if not (s2 >= span[1] or e2 + 1 <= span[0]):
                ok = False; break
        if ok:
            return s - st
    return None

def demote_versym(e, want):
    """Set .gnu.version of the named dynsym symbols to 1 (global, unversioned)
    so a plain (version-less) shim export satisfies the lookup on bionic 7."""
    d = e.d
    vs = e.section(".gnu.version")
    symtab = e.section(".dynsym")
    strtab = e.section(".dynstr")
    n_sym = symtab[5] // (24 if e.is64 else 16)
    hit = set()
    for i in range(n_sym):
        if e.is64:
            st_name, = struct.unpack_from("<I", d, symtab[4] + i * 24)
        else:
            st_name, = struct.unpack_from("<I", d, symtab[4] + i * 16)
        if not st_name:
            continue
        end = d.index(b"\x00", strtab[4] + st_name)
        nm = d[strtab[4] + st_name:end].decode("latin1")
        if nm in want:
            struct.pack_into("<H", d, vs[4] + 2 * i, 1)
            hit.add(nm)
    assert hit == set(want), f"versym demote: missing {set(want) - hit}"

def demote_all_versym(e):
    """Set EVERY .gnu.version entry > 1 to 1 (global, unversioned) so plain
    (version-less) lookups satisfy them on bionic 7 against shim/system exports."""
    d = e.d
    vs = e.section(".gnu.version")
    n_sym = e.section(".dynsym")[5] // (24 if e.is64 else 16)
    demoted = 0
    for i in range(n_sym):
        v, = struct.unpack_from("<H", d, vs[4] + 2 * i)
        if v > 1:
            struct.pack_into("<H", d, vs[4] + 2 * i, 1)
            demoted += 1
    return demoted

def find_dynstr_tail_slack(e, entries):
    """The unreferenced tail of .dynstr (bytes after the last referenced NUL to
    the section end). Writing the shim name there keeps BOTH bionic-7 views
    (soinfo/vaddr and ElfReader/file-fragment) consistent — required for exec'd
    cores. Returns (name_offset, slack_len) or None when the slack is too small."""
    d = e.d
    st = e.section(".dynstr")
    st_abs, st_size = st[4], st[5]
    max_end = st_abs
    symtab = e.section(".dynsym")
    n_sym = symtab[5] // (24 if e.is64 else 16)
    for i in range(n_sym):
        if e.is64:
            st_name, = struct.unpack_from("<I", d, symtab[4] + i * 24)
        else:
            st_name, = struct.unpack_from("<I", d, symtab[4] + i * 16)
        if st_name == 0:
            continue
        max_end = max(max_end, d.index(b"\x00", st_abs + st_name))
    for t, v in entries:
        if t in (1, 14, 15, 29):
            max_end = max(max_end, d.index(b"\x00", st_abs + v))
    if any(t == 0x6ffffffe for t, _ in entries):
        verneed_vaddr = next(v for t, v in entries if t == 0x6ffffffe)
        cnt = next(v for t, v in entries if t == 0x6fffffff)
        vo = e.vaddr_to_off(verneed_vaddr)
        pos = vo
        for _ in range(cnt):
            vn_version, vn_cnt, vn_file, vn_aux, vn_next = struct.unpack_from("<HHIII", d, pos)
            max_end = max(max_end, d.index(b"\x00", st_abs + vn_file))
            aux = pos + vn_aux
            for _ in range(vn_cnt):
                vna_hash, vna_flags, vna_other, vna_name, vna_next = struct.unpack_from("<IHHII", d, aux)
                max_end = max(max_end, d.index(b"\x00", st_abs + vna_name))
                if vna_next == 0:
                    break
                aux += vna_next
            if vn_next == 0:
                break
            pos += vn_next
    slack_len = st_size - (max_end + 1 - st_abs)
    if slack_len < len(SHIM_BYTES):
        return None
    return (max_end + 1 - st_abs, slack_len)

RELR_TAGS = (0x6fffe000, 0x6fffe001, 0x6fffe003)

def explicit_implicit_needed(e, body):
    """Newer linkers (bionic 8.1+/9) require every verneed vn_file to appear in
    DT_NEEDED ("cannot find X from verneed[i] in DT_NEEDED list"). Android only
    injects libc/libdl/libm into the resolution set; to satisfy strict linkers
    we add explicit DT_NEEDED entries for each vn_file, pointing at their
    EXISTING .dynstr strings (in-place => consistent for both bionic views,
    and on Android 7 they dedupe to already-loaded libc/libdl/libm)."""
    d = e.d
    st = e.section(".dynstr")[4]
    needed_names = set()
    for t, v in body:
        if t == 1:
            end = d.index(b"\x00", st + v)
            needed_names.add(d[st + v:end].decode("latin1"))
    vn_va = next((v for t, v in body if t == 0x6ffffffe), None)
    vn_cnt = next((v for t, v in body if t == 0x6fffffff), 0)
    if vn_va is None:
        return 0
    vo = e.vaddr_to_off(vn_va)
    pos = vo
    added = 0
    for _ in range(vn_cnt):
        vn_version, vn_cnt2, vn_file, vn_aux, vn_next = struct.unpack_from("<HHIII", d, pos)
        end = d.index(b"\x00", st + vn_file)
        nm = d[st + vn_file:end].decode("latin1")
        if nm not in needed_names:
            body.append([1, vn_file])
            needed_names.add(nm)
            added += 1
        if vn_next == 0:
            break
        pos += vn_next
    return added

def relr_offsets_lief(path, classic_offs):
    bb = lief.parse(path)
    offs = set()
    for r in bb.relocations:
        if str(r.type).endswith("RELATIVE"):
            o = int(r.address)
            if o not in classic_offs:
                offs.add(o)
    return sorted(offs)

apk = zipfile.ZipFile(P79APK)
aar_zip = zipfile.ZipFile(AAR)
aar_gojni = {}
for abi in ABI_CFG:
    aar_gojni[abi] = aar_zip.read("jni/%s/libgojni.so" % abi)

for abi, cfg in ABI_CFG.items():
    print(f"##### {abi} #####")
    libs_dir = os.path.join(LIBS, abi)
    os.makedirs(libs_dir, exist_ok=True)
    for fn in ["libgojni.so", "libaether.so", "libhev-socks5-tunnel.so", "libhevsockstun.so"]:
        src_kind, src_name = PRISTINE[fn]
        if src_kind == "aar":
            pristine = aar_gojni[abi]
        elif src_kind == "p76":
            pristine = open(os.path.join(P76LIBS, abi, fn), "rb").read()
        else:
            n = "lib/%s/%s" % (abi, src_name)
            if n not in apk.namelist():
                print(f"  {n} not in P79 APK — skip")
                continue
            pristine = apk.read(n)
        dst = os.path.join(libs_dir, fn)
        open(dst, "wb").write(pristine)
        e = Elf(pristine, cfg["is64"])
        dynsize = e.dynsize
        entries = e.dynamic_entries()
        need = fn in NEED_SHIM
        demoted = 0
        if need:
            demote_versym(e, VERSYM_DEMOTE[fn])
        # Fresh cores have no shim wiring — only ADD when absent. NEVER rewrite
        # other NEEDED values — bionic 9 resolves verneed vn_file against LOADED
        # children; losing libdl/libc NEEDED breaks prelink.
        shim_off = None
        if need:
            _st = e.section(".dynstr")[4]
            for t, v in entries:
                if t == 1:
                    _end = e.d.index(b"\x00", _st + v)
                    if bytes(e.d[_st + v:_end]) == SHIM_NAME.encode():
                        shim_off = v
                        break
        add_shim = need and shim_off is None

        # classic prefix
        cs_name = ".rela.dyn" if cfg["is64"] else ".rel.dyn"
        if cs_name in e.names:
            cs = e.section(cs_name)
            classic_raw = bytes(e.d[cs[4]:cs[4] + cs[5]])
        else:
            classic_raw = b""
        n_classic = len(classic_raw) // (24 if cfg["is64"] else 8)
        classic_offs = set()
        if cfg["is64"]:
            for k in range(n_classic):
                o, = struct.unpack_from("<Q", classic_raw, k * 24)
                classic_offs.add(o)
        else:
            for k in range(n_classic):
                o, = struct.unpack_from("<I", classic_raw, k * 8)
                classic_offs.add(o)

        rels = relr_offsets_lief(dst, classic_offs)
        if not rels:
            print(f"  {fn}: no packed relative relocs — skip")
            continue

        # build classic table
        tbl = bytearray(classic_raw)
        bad = 0
        for off in rels:
            fo = e.vaddr_to_off(off)
            if fo is None:
                bad += 1
                if cfg["is64"]:
                    tbl += struct.pack("<QQq", off, cfg["rel_type"], 0)
                else:
                    tbl += struct.pack("<II", off, cfg["rel_type"])
                continue
            if cfg["is64"]:
                addend, = struct.unpack_from("<Q", e.d, fo)
                tbl += struct.pack("<QQq", off, cfg["rel_type"], addend)
            else:
                tbl += struct.pack("<II", off, cfg["rel_type"])  # addend in-place, untouched

        # extension region
        last_i = max(i for i, ph in enumerate(e.phs) if ph[0] == 1)
        last = e.phs[last_i]
        F = e.F
        l_off, l_vaddr = last[F["off"]], last[F["vaddr"]]
        ext_file = align_up(len(e.d), PAGE)
        bss = last[F["memsz"]] - last[F["filesz"]]
        new_seg_i = None
        if bss > 0:
            # The last LOAD carries a BSS (gojni: ~34MB Go-runtime globals; aether:
            # small). Extending THAT segment would (a) erase the bss when
            # memsz:=filesz and (b) map the tables over the bss vaddr range —
            # clobbering live globals (the Go runtime SIGSEGVs). Instead: build a
            # NEW PT_LOAD in the PT_NOTE phdr slot (the android.ident note is
            # dead at runtime), vaddr placed past the bss end. Last LOAD untouched.
            new_seg_i = next(i for i, ph in enumerate(e.phs) if ph[0] == 4)
            ext_vaddr = align_up(l_vaddr + last[F["memsz"]], PAGE)
        else:
            # proven P76 path for bss-less libs (hev/hevsockstun)
            ext_vaddr = l_vaddr + (ext_file - l_off)

        # ALL extension-region layout (T2/T3-proven: the loader processes the
        # relocated array+table cleanly):
        #   ext: [ .dynstr copy + shim name ][ compact dynamic array ][ classic table ]
        # The shim name lives INSIDE the new strtab (a string index past
        # DT_STRSZ aborts bionic 9's linker: "get_string CHECK failed").
        # The last PT_LOAD (and its BSS) is never touched.
        dp = next(ph for ph in e.phs if ph[0] == 2)
        dyn_ph_i = next(i for i, ph in enumerate(e.phs) if ph[0] == 2)
        body = [en for en in entries if en[0] != 0 and en[0] not in RELR_TAGS]
        imp = explicit_implicit_needed(e, body)
        if add_shim:
            body.insert(0, [1, 0])  # provisional NEEDED; value fixed below
        ndsz = len(body) * e.dynsize + e.dynsize

        strtab_sec = e.section(".dynstr")
        S = strtab_sec[5]                                # old .dynstr size
        new_strsz = S + len(SHIM_BYTES) if add_shim else S
        name_off = S if add_shim else None               # offset in the NEW strtab
        st_copy_file = ext_file
        dyn_file = align_up(ext_file + new_strsz, 8)
        dyn_vaddr = ext_vaddr + (dyn_file - ext_file)
        tbl_file = align_up(dyn_file + ndsz, 8)
        tbl_vaddr = ext_vaddr + (tbl_file - ext_file)
        new_end = tbl_file + len(tbl)

        # final array with corrected values
        new_dyn = bytearray()
        got = set()
        for idx, (t, v) in enumerate(body):
            if add_shim and idx == 0 and t == 1:
                v = name_off
            elif t == 5:
                v = ext_vaddr; got.add("strtab")
            elif t == 10:
                v = new_strsz; got.add("strsz")
            elif (cfg["is64"] and t == 7) or (not cfg["is64"] and t == 17):
                v = tbl_vaddr; got.add("addr")
            elif (cfg["is64"] and t == 8) or (not cfg["is64"] and t == 18):
                v = len(tbl); got.add("size")
            elif (cfg["is64"] and t == 9) or (not cfg["is64"] and t == 19):
                v = 24 if cfg["is64"] else 8; got.add("ent")
            new_dyn += struct.pack(e.dynfmt, t, v)
        new_dyn += struct.pack(e.dynfmt, 0, 0)
        assert len(new_dyn) == ndsz, (fn, len(new_dyn), ndsz)
        want_got = {"addr", "size", "ent"} | ({"strtab", "strsz"} if add_shim else set())
        assert want_got <= got, f"{fn}: missing {want_got - got}"

        newdata = bytearray(e.d) + bytearray(ext_file - len(e.d))
        newdata += bytes(e.d[strtab_sec[4]:strtab_sec[4] + S])   # faithful dynstr copy
        if add_shim:
            newdata += SHIM_BYTES
        newdata += bytearray(dyn_file - len(newdata))
        newdata += new_dyn
        newdata += bytearray(tbl_file - len(newdata))
        newdata += tbl
        assert len(newdata) == new_end, (fn, len(newdata), new_end)

        # segment placement: the repurposed PT_NOTE phdr as the new PT_LOAD for
        # bss-carrying libs (gojni/aether); the proven last-LOAD extension for
        # bss-less libs (hev/hevsockstun)
        seg_len = new_end - ext_file
        if new_seg_i is not None:
            if e.is64:
                struct.pack_into("<IIQQQQQQ", newdata, e.e_phoff + new_seg_i * e.e_phentsize,
                                 1, 6, ext_file, ext_vaddr, ext_vaddr, seg_len, seg_len, PAGE)
            else:
                struct.pack_into("<IIIIIIII", newdata, e.e_phoff + new_seg_i * e.e_phentsize,
                                 1, ext_file, ext_vaddr, ext_vaddr, seg_len, seg_len, 6, PAGE)
        else:
            nf = new_end - l_off
            if e.is64:
                struct.pack_into("<IIQQQQQQ", newdata, e.e_phoff + last_i * e.e_phentsize,
                                 last[0], last[1], l_off, l_vaddr, last[4], nf, nf, last[7])
            else:
                struct.pack_into("<IIIIIIII", newdata, e.e_phoff + last_i * e.e_phentsize,
                                 last[0], l_off, l_vaddr, last[3], nf, nf, last[6], last[7])
        # retarget PT_DYNAMIC to the relocated compact array (no RELR tags)
        if e.is64:
            struct.pack_into("<IIQQQQQQ", newdata, e.e_phoff + dyn_ph_i * e.e_phentsize,
                             2, e.phs[dyn_ph_i][1], dyn_file, dyn_vaddr, dyn_vaddr, ndsz, ndsz, 16)
        else:
            struct.pack_into("<IIIIIIII", newdata, e.e_phoff + dyn_ph_i * e.e_phentsize,
                             2, dyn_file, dyn_vaddr, dyn_vaddr, ndsz, ndsz, e.phs[dyn_ph_i][6], 8)
        # patch the section headers too (bionic's dep expansion reads them)
        dyn_sec_i = e.names.index(".dynamic")
        dvals = list(e.secs[dyn_sec_i])
        dvals[3], dvals[4], dvals[5] = dyn_vaddr, dyn_file, ndsz
        struct.pack_into(e.secfmt, newdata, e.e_shoff + dyn_sec_i * e.e_shentsize, *dvals)
        st_sec_i = e.names.index(".dynstr")
        svals = list(e.secs[st_sec_i])
        svals[3], svals[4], svals[5] = ext_vaddr, ext_file, new_strsz
        struct.pack_into(e.secfmt, newdata, e.e_shoff + st_sec_i * e.e_shentsize, *svals)
        print(f"  ext @{ext_file:#x}/{ext_vaddr:#x}: dynstr[{S}+{len(SHIM_BYTES) if add_shim else 0}] "
              f"dyn@{dyn_file:#x}/{dyn_vaddr:#x}+{ndsz} tbl@{tbl_file:#x}/{tbl_vaddr:#x}+{len(tbl)} ; "
              f"RELR removed; implicit-NEEDED +{imp}; shim={'newstrtab+' + hex(name_off) if add_shim else ('kept' if shim_off is not None else 'none')}")

        open(dst, "wb").write(newdata)
        print(f"  FIXED {fn}: classic={n_classic} packed={len(rels)} total={len(tbl)//(24 if cfg['is64'] else 8)} "
              f"bad={bad} size={len(newdata)}")
# Verbatim copies: psiphon/lyrebird are fully static ET_EXEC (no PT_DYNAMIC) —
# copied from the official P83 APK for the ABIs that already ship them; the
# bundled Psiphon server list (assets) is refreshed from the official APK too.
for _abi in ("arm64-v8a", "armeabi-v7a", "x86_64"):
    for _fn in ("libpsiphon-tunnel-core.so", "liblyrebird.so"):
        _n = "lib/%s/%s" % (_abi, _fn)
        if _n in apk.namelist():
            open(os.path.join(LIBS, _abi, _fn), "wb").write(apk.read(_n))
            print(f"  copied verbatim {_abi}/{_fn} ({len(apk.read(_n))} bytes)")
for _fn in ("psiphon_servers.dat", "psiphon_servers.stamp"):
    _n = "assets/" + _fn
    if _n in apk.namelist():
        open(os.path.join(r"D:\Kit-Update\android7-hybrid\github\repo\V2rayNG\app\src\main\assets", _fn), "wb").write(apk.read(_n))
        print(f"  asset {_fn} refreshed from official P83 APK")
print("done")
