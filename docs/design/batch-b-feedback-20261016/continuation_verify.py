# -*- coding: utf-8 -*-
"""
续审补充验证器 — 2026-10-16 batch-b-visual 局部静态候选（recovery continuation）

只读全部输入；唯一输出 = 同目录 continuation-checks.json。
纯 Python 标准库。两块内容：
  A. 原 15 通过项的轻量独立复算（入口/退出快照、renderer 字节、board/palette 范围、
     暖橙槽数学、94 色对、26 红线底 + 7 保留、无 alpha、PNG 头、meta/来源/render-result）
  B. 本续审核心（最高优先）：两个 AA 像素探针失败的独立裁定
     —— 自解码 PNG 取 x334..406 / y399..406 像素；并用原带描边的两张旧 PNG
     以原 board 颜色做真实负对照，证明修正判据不削弱（旧图必须被拒绝）。
"""
import datetime
import hashlib
import json
import re
import struct
import zlib
from pathlib import Path

ROOT = Path('D:/code/schedule-sync')
SDD = ROOT / '.superpowers/sdd/2026-09-29-01-upgrade-wave/batch-b-visual'
CFB = SDD / 'controller-feedback-20261016'
REC = CFB / 'recovery-01'
OPRE = SDD / 'feedback-visual-scoped-review-20261016'
ORIG = ROOT / 'docs/design/batch-b-design-20261016'
OUT = Path(__file__).resolve().parent
RESULT = OUT / 'continuation-checks.json'

checks = []


def add(cid, desc, ok, detail=None):
    ok = bool(ok)
    checks.append({'id': cid, 'desc': desc, 'pass': ok, 'detail': detail})
    print('[{}] {} :: {}'.format('PASS' if ok else 'FAIL', cid, '' if detail is None else str(detail)[:230]), flush=True)
    return ok


def sha256_file(p):
    return hashlib.sha256(Path(p).read_bytes()).hexdigest()


# ---------- WCAG 数学（与所审 prepare/旧校验语义一致，标准公式） ----------
def luminance(h):
    vals = [int(h[i:i + 2], 16) / 255 for i in (1, 3, 5)]
    vals = [v / 12.92 if v <= .04045 else ((v + .055) / 1.055) ** 2.4 for v in vals]
    return sum(x * y for x, y in zip(vals, (.2126, .7152, .0722)))


def contrast(a, b):
    lo, hi = sorted([luminance(a), luminance(b)])
    return (hi + .05) / (lo + .05)


def tint(h, f, bg):
    return '#' + ''.join('%02X' % round(int(h[i:i + 2], 16) * f + int(bg[i:i + 2], 16) * (1 - f)) for i in (1, 3, 5))


def close(a, b, tol=1e-9):
    return abs(a - b) <= tol * max(1.0, abs(a), abs(b))


def hx(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


# ---------- 前任纯 decode_png 函数（逐字抽取自 recovery-01/verify_scoped_review.py L420-482，只取函数） ----------
def decode_png(p):
    data = Path(p).read_bytes()
    assert data[:8] == b'\x89PNG\r\n\x1a\n'
    pos, idat = 8, []
    w = h = bd = ct = inter = 0
    while pos + 8 <= len(data):
        ln = int.from_bytes(data[pos:pos + 4], 'big')
        typ = data[pos + 4:pos + 8]
        ch = data[pos + 8:pos + 8 + ln]
        if typ == b'IHDR':
            w, h, bd, ct, comp, filt, inter = struct.unpack('>IIBBBBB', ch)
        elif typ == b'IDAT':
            idat.append(ch)
        elif typ == b'IEND':
            break
        pos += 12 + ln
    bpp = {6: 4, 2: 3}.get(ct)
    assert bpp and bd == 8 and inter == 0, 'unsupported png ct={} bd={} inter={}'.format(ct, bd, inter)
    raw = zlib.decompress(b''.join(idat))
    stride = w * bpp
    rows = []
    prev = bytes(stride)
    off = 0
    for _ in range(h):
        ft = raw[off]
        off += 1
        line = bytearray(raw[off:off + stride])
        off += stride
        if ft == 1:
            for i in range(bpp, stride):
                line[i] = (line[i] + line[i - bpp]) & 255
        elif ft == 2:
            for i in range(stride):
                line[i] = (line[i] + prev[i]) & 255
        elif ft == 3:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                line[i] = (line[i] + ((a + prev[i]) >> 1)) & 255
        elif ft == 4:
            for i in range(stride):
                a = line[i - bpp] if i >= bpp else 0
                b = prev[i]
                c = prev[i - bpp] if i >= bpp else 0
                pp = a + b - c
                pa = pp - a
                pb = pp - b
                pc = pp - c
                if pa < 0:
                    pa = -pa
                if pb < 0:
                    pb = -pb
                if pc < 0:
                    pc = -pc
                if pa <= pb and pa <= pc:
                    pr = a
                elif pb <= pc:
                    pr = b
                else:
                    pr = c
                line[i] = (line[i] + pr) & 255
        rows.append(bytes(line))
        prev = line
    return {'w': w, 'h': h, 'bpp': bpp, 'rows': rows}


def png_header(p):
    data = Path(p).read_bytes()
    assert data[:8] == b'\x89PNG\r\n\x1a\n', 'bad signature'
    w, h, bd, ct, comp, filt, inter = struct.unpack('>IIBBBBB', data[16:29])
    return {'file': str(p), 'bytes': len(data), 'sha256': sha256_file(p), 'width': w, 'height': h,
            'bit_depth': bd, 'color_type': ct, 'interlace': inter}


def rgb(img, x, y):
    b = img['bpp']
    row = img['rows'][y]
    return tuple(row[x * b:x * b + 3])


def count_pattern(img, color):
    pat = bytes(color) + (b'\xff' if img['bpp'] == 4 else b'')
    return sum(row.count(pat) for row in img['rows'])


def near(p, t, tol=1.0):
    return all(abs(p[i] - t[i]) <= tol for i in range(3))


def fit_mix(pixel, bg, core, steps=1000):
    best = (9e9, None)
    for i in range(steps + 1):
        c = i / float(steps)
        r = max(abs(pixel[k] - (bg[k] + c * (core[k] - bg[k]))) for k in range(3))
        if r < best[0]:
            best = (r, c)
    return best


# ================= A. 轻量复算（原 15 通过项） =================
fixed = json.loads((CFB / 'review-fixed-inputs.json').read_text(encoding='utf-8'))


def snapshot():
    rows = []
    for e in fixed:
        p = Path(e['path'])
        st = p.stat()
        a = sha256_file(p)
        rows.append({'path': str(p), 'size_ok': st.st_size == e['size'],
                     'sha_ok': a == e['sha256'], 'mtime_ok': st.st_mtime_ns == e['mtime_ns'],
                     'actual_size': st.st_size, 'actual_sha256': a})
    return rows


entry = snapshot()
add('entry_snapshot_38_recheck', '38 件固定输入 size+sha256+mtime 按清单复核（本轮再快照）',
    len(entry) == 38 and all(r['size_ok'] and r['sha_ok'] and r['mtime_ok'] for r in entry),
    {'files': len(entry), 'size_sha_ok': sum(r['size_ok'] and r['sha_ok'] for r in entry),
     'mtime_ok': sum(r['mtime_ok'] for r in entry),
     'mismatch': [r['path'] for r in entry if not (r['size_ok'] and r['sha_ok'] and r['mtime_ok'])]})

# ---- 前任两代产物完整性（原件不能覆盖） ----
raw = json.loads((REC / 'raw-checks.json').read_text(encoding='utf-8'))
prior15 = [c['id'] for c in raw['checks'] if c['pass']]
prior_failed = [c['id'] for c in raw['checks'] if not c['pass']]
rec_script_sha = sha256_file(REC / 'verify_scoped_review.py')
orig_domain_script_sha = sha256_file(OPRE / 'verify_scoped_review.py')
orig_raw = json.loads((OPRE / 'raw-checks.json').read_text(encoding='utf-8'))
fellow_src = Path(__file__).read_text(encoding='utf-8')
fn_pat = re.compile(r"def decode_png\(p\):.*?\n    return \{'w': w, 'h': h, 'bpp': bpp, 'rows': rows\}", re.S)
mine_fn = fn_pat.search(fellow_src)
prior_fn = fn_pat.search((REC / 'verify_scoped_review.py').read_text(encoding='utf-8'))
dec_verbatim = bool(mine_fn and prior_fn and mine_fn.group(0) == prior_fn.group(0))

prev_ok = (sha256_file(REC / 'raw-checks.json') == '75a99993f4fbc24919022249afc0c6f6a70b96f79c0374656641a8687e255c03'
           and raw['script']['sha256'] == rec_script_sha
           and len(raw['checks']) == 17 and prior_failed == ['png_pixel_probe_light', 'png_pixel_probe_dark']
           and len(prior15) == 15
           and sha256_file(OPRE / 'raw-checks.json') == '3d9df4317c38fe900eb76da69244a0981d63caedea96843df529ae8f1fe04a6b'
           and orig_raw['failed_count'] == 4
           and orig_domain_script_sha == rec_script_sha and dec_verbatim)
add('prior_artifacts_integrity_recheck',
    '最新 raw（17 项、15 过 2 失）与旧域 raw（4 失，由其记录的旧脚本 sha 生成）均按已知 sha 原样保留；最新脚本逐字复制链成立',
    prev_ok, {'recovery_raw_sha': sha256_file(REC / 'raw-checks.json'),
              'recovery_script_sha': rec_script_sha, 'raw_recorded_script_sha': raw['script']['sha256'],
              'prior_failed': prior_failed, 'orig_raw_sha': sha256_file(OPRE / 'raw-checks.json'),
              'orig_raw_failed_count': orig_raw['failed_count'],
              'orig_raw_recorded_script_sha': orig_raw['script']['sha256'],
              'orig_domain_script_on_disk_sha': orig_domain_script_sha, 'decode_png_verbatim_reuse': dec_verbatim})

# ---- renderer 字节可逆 diff ----
old_ps_b = (ORIG / '渲染/render-review-board.ps1').read_bytes()
new_ps_b = (CFB / 'render-review-board.ps1').read_bytes()
old_stmt = b'if($j -eq 3){Line ($cx+2) ($cy+85) ($cx+$cw-2) ($cy+85) $m.casing 4;Line ($cx+2) ($cy+85) ($cx+$cw-2) ($cy+85) $t.nowLine 2}'
new_stmt = b'if($j -eq 3){Line ($cx+2) ($cy+85) ($cx+$cw-2) ($cy+85) $m.now_line_color_on_sample 2}'
ps_recon = old_ps_b.replace(old_stmt, new_stmt) == new_ps_b
ps_rev = new_ps_b.replace(new_stmt, old_stmt) == old_ps_b
ps_ok = (old_ps_b.count(old_stmt) == 1 and new_ps_b.count(new_stmt) == 1 and ps_recon and ps_rev
         and new_ps_b.count(b'$m.casing') == 0 and old_ps_b.lower().count(b'casing') == 1
         and new_ps_b.lower().count(b'casing') == 0
         and old_ps_b.count(b'Line (') - new_ps_b.count(b'Line (') == 1)
add('ps1_reversible_diff_recheck',
    'PS1 = 原文件仅该一语句替换（双向字节相等）；删 casing4、保留 2px 红芯；无新增构造空间',
    ps_ok, {'old_stmt_count': old_ps_b.count(old_stmt), 'new_stmt_count': new_ps_b.count(new_stmt),
            'forward_reconstruction': ps_recon, 'reverse_recovery': ps_rev,
            'm_casing_leftover': new_ps_b.count(b'$m.casing'),
            'Line_call_delta': old_ps_b.count(b'Line (') - new_ps_b.count(b'Line (')})

# ---- board-data 范围 recheck（轻量） ----
def jdiff(a, b, path=''):
    out = []
    if isinstance(a, dict) and isinstance(b, dict):
        for k in list(a.keys()) + [k for k in b.keys() if k not in a]:
            pa = '{}/{}'.format(path, k)
            if k not in a:
                out.append({'path': pa, 'change': 'added'})
            elif k not in b:
                out.append({'path': pa, 'change': 'removed'})
            else:
                out.extend(jdiff(a[k], b[k], pa))
    elif isinstance(a, list) and isinstance(b, list):
        if len(a) != len(b):
            out.append({'path': path, 'change': 'length'})
        for i, (x, y) in enumerate(zip(a, b)):
            out.extend(jdiff(x, y, '{}/{}'.format(path, i)))
    else:
        if a != b:
            out.append({'path': path, 'change': 'changed'})
    return out


old_board = json.loads((ORIG / '渲染/board-data.json').read_text(encoding='utf-8'))
new_board = json.loads((CFB / 'board-data.json').read_text(encoding='utf-8'))
board_diffs = jdiff(old_board, new_board)
allowed_board = {
    '/status', '/title', '/subtitle', '/footer/0', '/footer/1', '/split_footer/0', '/split_footer/1',
    '/modes/0/palette_note', '/modes/0/courses/3/background', '/modes/0/courses/3/title', '/modes/0/courses/3/meta',
    '/modes/0/courses/3/text_contrast', '/modes/0/courses/3/derivation', '/modes/0/courses/3/needs_edge',
    '/modes/0/casing', '/modes/1/casing', '/modes/0/now_line_color_on_sample', '/modes/1/now_line_color_on_sample',
    '/modes/0/now_line_contract', '/modes/1/now_line_contract',
}
unexpected_board = [d for d in board_diffs if d['path'] not in allowed_board and not d['path'].startswith('/sources/')]
eq_flags = {
    'light_courses_except3_identical': all(old_board['modes'][0]['courses'][i] == new_board['modes'][0]['courses'][i] for i in (0, 1, 2, 4, 5, 6, 7)),
    'dark_all_courses_identical': old_board['modes'][1]['courses'] == new_board['modes'][1]['courses'],
    'all_tokens_identical_both_modes': old_board['modes'][0]['tokens'] == new_board['modes'][0]['tokens'] and old_board['modes'][1]['tokens'] == new_board['modes'][1]['tokens'],
    'all_buttons_identical_both_modes': old_board['modes'][0]['buttons'] == new_board['modes'][0]['buttons'] and old_board['modes'][1]['buttons'] == new_board['modes'][1]['buttons'],
    'all_badges_identical_both_modes': old_board['modes'][0]['badges'] == new_board['modes'][0]['badges'] and old_board['modes'][1]['badges'] == new_board['modes'][1]['badges'],
    'original_five_identical_both_modes': old_board['modes'][0]['original_five'] == new_board['modes'][0]['original_five'] and old_board['modes'][1]['original_five'] == new_board['modes'][1]['original_five'],
    'boundary_course_identical_both_modes': old_board['modes'][0]['boundary_course'] == new_board['modes'][0]['boundary_course'] and old_board['modes'][1]['boundary_course'] == new_board['modes'][1]['boundary_course'],
    'labels_canvas_ink_identical': all(old_board[k] == new_board[k] for k in ('canvas', 'ink', 'subInk', 'labels', 'sample_scope')),
    'cta_button_light_C15024_FFFFFF_unchanged': new_board['modes'][0]['buttons'][1] == old_board['modes'][0]['buttons'][1] == {'label': '关键操作', 'fill': '#C15024', 'text': '#FFFFFF', 'edge': ''},
    'attentionFillStrong_token_unchanged': new_board['modes'][0]['tokens']['attentionFillStrong'] == '#C15024',
}
def walk_strings(o):
    if isinstance(o, dict):
        for v in o.values():
            yield from walk_strings(v)
    elif isinstance(o, list):
        for v in o:
            yield from walk_strings(v)
    elif isinstance(o, str):
        yield o


viol_board = [s for s in walk_strings(new_board) if s.startswith('#') and not re.fullmatch(r'#[0-9A-F]{6}', s)]
add('board_scope_equality_recheck',
    'board：仅亮色 index3 底/字/派生/needs_edge + casing/now_line 字段变化；其它课程/tokens/按钮/五母色/CTA 全等；无 alpha 色值',
    len(unexpected_board) == 0 and all(eq_flags.values()) and len(viol_board) == 0,
    {'diff_count': len(board_diffs), 'unexpected': unexpected_board, 'flags': eq_flags,
     'hex_violations': viol_board})

# ---- palette R2.1 范围 recheck ----
pal_old = json.loads((ORIG / '数据/课程R2色板.json').read_text(encoding='utf-8'))
pal_new = json.loads((CFB / 'course-palette-r2.1.json').read_text(encoding='utf-8'))
pal_diffs = jdiff(pal_old, pal_new)
allowed_pal = {'/version', '/status', '/user_revision_scope', '/validation/minimum_text_contrast',
               '/modes/0/cells/3/background', '/modes/0/cells/3/title', '/modes/0/cells/3/meta',
               '/modes/0/cells/3/text_contrast', '/modes/0/cells/3/derivation'}
unexpected_pal = [d for d in pal_diffs if d['path'] not in allowed_pal]
min_text = round(min(contrast(c['title'], c['background']) for m in pal_new['modes'] for c in m['cells']), 4)
pal_flags = {
    'dark_cells_identical': pal_old['modes'][1]['cells'] == pal_new['modes'][1]['cells'],
    'light_cells_except3_identical': all(pal_old['modes'][0]['cells'][i] == pal_new['modes'][0]['cells'][i] for i in (0, 1, 2, 4, 5, 6, 7)),
    'original_five_and_derived_three_identical': (pal_old['modes'][0]['original_five'] == pal_new['modes'][0]['original_five'] and pal_old['modes'][1]['original_five'] == pal_new['modes'][1]['original_five'] and pal_old['modes'][0]['derived_three'] == pal_new['modes'][0]['derived_three'] and pal_old['modes'][1]['derived_three'] == pal_new['modes'][1]['derived_three']),
    'slot3_fields_equal_board_slot3': all(pal_new['modes'][0]['cells'][3][k] == new_board['modes'][0]['courses'][3][k] for k in ('background', 'title', 'meta', 'text_contrast', 'derivation')),
    'min_text_contrast_cache_ok': min_text == pal_new['validation']['minimum_text_contrast'],
    'version_status_ok': pal_new['version'] == 'R2.1-USER-FEEDBACK-CANDIDATE' and pal_new['status'] == 'VISUAL_REVISION_CANDIDATE_NOT_IMPLEMENTED_NOT_APPROVED',
}
add('palette_r21_scope_recheck',
    'R2.1：仅亮 slot3 底/字/派生 + 版本/状态/范围说明（最小对比缓存重算）；暗色与其它槽、母色、派生三色全等',
    len(unexpected_pal) == 0 and all(pal_flags.values()), {'diff_count': len(pal_diffs), 'unexpected': unexpected_pal, 'flags': pal_flags, 'computed_min': min_text})

# ---- 暖橙槽数学 recheck ----
nc3 = new_board['modes'][0]['courses'][3]
oc3 = old_board['modes'][0]['courses'][3]
warm_expected_bg = tint('#E45F2B', .16, '#FFFFFF')
warm_ratio = contrast('#A8431A', '#FBE5DD')
gate = contrast('#FBE5DD', '#FFFFFF')
warm_ok = (nc3['background'] == '#FBE5DD' == warm_expected_bg and nc3['title'] == nc3['meta'] == '#A8431A'
           and round(warm_ratio, 4) == nc3['text_contrast'] and nc3['needs_edge'] is True
           and oc3['background'] == '#C15024' and oc3['title'] == '#FFFFFF'
           and '用户指定淡底深字' in nc3['derivation'] and gate < 3
           and all(nc3[k] == oc3[k] for k in ('index', 'name', 'anchor', 'sample_title', 'sample_meta', 'sample_name')))
add('warm_slot_math_recheck',
    '#FBE5DD=#E45F2B@16%白底实色混合；#A8431A/#FBE5DD 对比缓存 4.9828 重算一致；needs_edge 门 <3 成立；槽级（非特例）字段保留',
    warm_ok, {'tint_result': warm_expected_bg, 'computed_ratio_rounded4': round(warm_ratio, 4), 'cache': nc3['text_contrast'], 'gate': gate})

# ---- 94 非红线色对 recompute ----
my_pairs = []
for mode in new_board['modes']:
    th, t = mode['id'], mode['tokens']
    for i, c in enumerate(mode['courses']):
        for kind in ('title', 'meta'):
            r = contrast(c[kind], c['background'])
            my_pairs.append({'label': '{} course {} {}'.format(th, i, kind), 'fg': c[kind], 'bg': c['background'], 'ratio': r, 'threshold': 4.5, 'pass': r >= 4.5})
        if c['needs_edge']:
            r = contrast(c['title'], t['bgPage'])
            my_pairs.append({'label': '{} course {} edge vs page'.format(th, i), 'fg': c['title'], 'bg': t['bgPage'], 'ratio': r, 'threshold': 3, 'pass': r >= 3})
            r = contrast(c['title'], c['background'])
            my_pairs.append({'label': '{} course {} edge vs fill'.format(th, i), 'fg': c['title'], 'bg': c['background'], 'ratio': r, 'threshold': 3, 'pass': r >= 3})
    for b in mode['buttons'] + mode['badges']:
        r = contrast(b['text'], b['fill'])
        my_pairs.append({'label': '{} {}'.format(th, b['label']), 'fg': b['text'], 'bg': b['fill'], 'ratio': r, 'threshold': 4.5, 'pass': r >= 4.5})
    token_rows = [('header', t['textPrimary'], t['bgPage'], 4.5), ('subtext', t['textSecondary'], t['bgPage'], 4.5),
                  ('field value', t['textPrimary'], t['bgCard'], 4.5), ('field label', t['infoText'], t['bgCard'], 4.5),
                  ('field error', t['errorText'], t['bgPage'], 4.5), ('dialog title', t['textPrimary'], t['bgCell'], 4.5),
                  ('dialog cancel', t['infoText'], t['bgCell'], 4.5), ('danger button', t['errorOn'], t['error'], 4.5),
                  ('drag text', t['textPrimary'], mode['drag_fill'], 4.5), ('tab text', t['infoText'], mode['tab_fill'], 4.5),
                  ('focused border', mode['field_border'], t['bgCard'], 3), ('error border', t['error'], t['bgCard'], 3),
                  ('switch thumb', t['activeOn'], t['activeFill'], 3)]
    for lb, fg, bg, thv in token_rows:
        r = contrast(fg, bg)
        my_pairs.append({'label': '{} {}'.format(th, lb), 'fg': fg, 'bg': bg, 'ratio': r, 'threshold': thv, 'pass': r >= thv})
saved = json.loads((CFB / 'static-color-checks.json').read_text(encoding='utf-8'))
saved_pairs = saved['non_line_pairs']
pair_mism = [i for i, (sv, mv) in enumerate(zip(saved_pairs, my_pairs))
             if sv['label'] != mv['label'] or sv['fg'] != mv['fg'] or sv['bg'] != mv['bg']
             or not close(sv['ratio'], mv['ratio']) or sv['threshold'] != mv['threshold'] or bool(sv['pass']) != mv['pass']]
tm_count = sum(1 for p in my_pairs if ' course ' in p['label'] and p['label'].endswith((' title', ' meta')))
add('pairs94_recheck',
    '独立重算 94 非红线代表色对（含 32 课程标题/信息）：0 失败，逐项与 saved 相等',
    len(my_pairs) == 94 and tm_count == 32 and not pair_mism and all(p['pass'] for p in my_pairs)
    and saved['non_line_pair_count'] == 94 and saved['non_line_failed'] == 0,
    {'count': len(my_pairs), 'title_meta': tm_count, 'my_failed': sum(1 for p in my_pairs if not p['pass']), 'mismatches': pair_mism[:5]})

# ---- 26 红线底 + 7 保留 recompute ----
def first_qual(choices, bg):
    for idx, red in enumerate(choices):
        r = contrast(red, bg)
        if r >= 3:
            return idx, red, r
    return None


my_lines, my_orig = [], []
for mode in new_board['modes']:
    th, t = mode['id'], mode['tokens']
    grounds = {'course{}'.format(i): c['background'] for i, c in enumerate(mode['courses'])}
    grounds.update({k: t[k] for k in ('bgPage', 'bgCard', 'bgCell', 'bgChip')})
    grounds['drag_empty'] = mode['drag_fill']
    choices = [t['nowLine'], '#801316'] + ([t['error']] if th == 'dark' else [])
    for g, bg in grounds.items():
        hit = first_qual(choices, bg)
        my_lines.append({'theme': th, 'ground': g, 'fg': None if hit is None else hit[1], 'bg': bg,
                         'ratio': 0 if hit is None else hit[2], 'threshold': 3, 'pass': hit is not None})
        raw_r = contrast(t['nowLine'], bg)
        my_orig.append({'theme': th, 'ground': g, 'fg': t['nowLine'], 'bg': bg, 'ratio': raw_r, 'pass': raw_r >= 3})
feas = json.loads((CFB / 'red-no-outline-feasibility.json').read_text(encoding='utf-8'))
line_mism = [i for i, (sv, mv) in enumerate(zip(saved['line_pairs'], my_lines))
             if sv['theme'] != mv['theme'] or sv['ground'] != mv['ground'] or sv['fg'] != mv['fg'] or sv['bg'] != mv['bg']
             or not close(sv['ratio'], mv['ratio']) or sv['threshold'] != mv['threshold']]
contract_mism = 0
for mode in new_board['modes']:
    for sv, mv in zip(mode['now_line_contract']['grounds'], [m for m in my_lines if m['theme'] == mode['id']]):
        if sv['ground'] != mv['ground'] or sv['fg'] != mv['fg'] or not close(sv['ratio'], mv['ratio']) or sv['pass'] != mv['pass']:
            contract_mism += 1
feas_mism = sum(1 for sv, mv in zip(feas['new_no_casing_red_tone_proposal'], my_lines)
                if sv['ground'] != mv['ground'] or sv['fg'] != mv['fg'] or not close(sv['ratio'], mv['ratio']))
orig_fail = sorted('{} {}'.format(r['theme'], r['ground']) for r in my_orig if not r['pass'])
saved_fail = sorted('{} {}'.format(r['theme'], r['ground']) for r in saved['same_original_red_without_outline_pairs'] if not r['pass'])
feas_fail = sorted('{} {}'.format(r['theme'], r['ground']) for r in feas['preserve_original_red_without_casing'] if not r['passes_3'])
add('line_grounds26_and_orig7_recheck',
    '独立重算 26 无描边红线代表底（首个合法红与原芯删边后 7 条不足 3 如实保留）：与 saved/board 合同/feasibility 全等',
    (len(my_lines) == 26 and all(m['pass'] for m in my_lines) and not line_mism and contract_mism == 0 and feas_mism == 0
     and len(orig_fail) == 7 and orig_fail == saved_fail == feas_fail and saved['no_outline_line_failed'] == 0
     and saved['same_original_red_without_outline_failed'] == 7 and feas['plain_below_three'] == 7),
    {'line_count': len(my_lines), 'line_mism': line_mism[:5], 'contract_mism': contract_mism, 'feas_mism': feas_mism,
     'orig_below3': orig_fail})

# ---- meta / 来源 / render-result recheck ----
meta_ok = (saved['non_line_pair_count'] == 94 == len(saved['non_line_pairs']) and saved['non_line_failed'] == 0
           and saved['no_outline_line_pair_count'] == 26 == len(saved['line_pairs']) and saved['no_outline_line_failed'] == 0
           and saved['same_original_red_without_outline_failed'] == 7 and saved['changed_course_indices'] == {'light': [3], 'dark': []}
           and saved['all_controls_tokens_and_original_five_unchanged'] is True
           and str(saved['scope']).startswith('Actual representative static pairs only'))
rr = json.loads((CFB / 'render-result.json').read_text(encoding='utf-8'))
rr_ok = (rr['width'] == 1440 and rr['height'] == 1940 and rr['theme_panels'] == 2 and rr['main_course_cells'] == 16
         and rr['boundary_course_examples'] == 2 and rr['buttons'] == 6 and rr['not_app_screenshot'] is True
         and len(rr['split_paths']) == 2 and all(Path(p).exists() for p in rr['split_paths'])
         and {Path(p).name for p in rr['split_paths']} == {'review-light.png', 'review-dark.png'})
src_detail = []
for s in new_board['sources']:
    p = Path(s['path'])
    src_detail.append({'path': s['path'], 'exists': p.exists(),
                       'sha_ok': p.exists() and sha256_file(p) == s['sha256'],
                       'size_ok': p.exists() and p.stat().st_size == s['size']})
saved_src_same = saved['sources'] == new_board['sources']
add('meta_sources_render_recheck',
    'saved meta 计数 94/26/7 与变更集一致；4 个来源引用 sha/尺寸实核；render-result 计数与实际文件一致',
    meta_ok and rr_ok and len(src_detail) == 4 and all(d['exists'] and d['sha_ok'] and d['size_ok'] for d in src_detail) and saved_src_same,
    {'meta_ok': meta_ok, 'render_ok': rr_ok, 'sources': src_detail, 'saved_sources_equal': saved_src_same})

# ---- PNG 头 / alpha recheck ----
hdr_l = png_header(CFB / 'review-light.png')
hdr_d = png_header(CFB / 'review-dark.png')
hdr_t = png_header(CFB / 'global-integration.png')
raw_hdrs = raw['evidence']['png_headers']
hdr_match = all(hdr[k] == raw_hdrs[w][k] for hdr, w in ((hdr_l, 'light'), (hdr_d, 'dark'), (hdr_t, 'integration'))
                for k in ('bytes', 'sha256', 'width', 'height', 'bit_depth', 'color_type', 'interlace'))
add('png_headers_alpha_recheck',
    '三 PNG 头 740x1840 / 1440x1940、8bit、非隔行、sha/尺寸与前置 run 一致（light 65efb17b…, dark 2fa12843…）',
    (hdr_l['width'] == hdr_d['width'] == 740 and hdr_l['height'] == hdr_d['height'] == 1840
     and hdr_t['width'] == 1440 and hdr_t['height'] == 1940
     and all(h['bit_depth'] == 8 and h['interlace'] == 0 for h in (hdr_l, hdr_d, hdr_t)) and hdr_match),
    {'light': hdr_l, 'dark': hdr_d, 'integration': hdr_t, 'equal_to_prior_run': hdr_match})

# ================= B. 最高优先：AA 像素裁定 + 旧图负对照 =================
img_nl = decode_png(CFB / 'review-light.png')
img_nd = decode_png(CFB / 'review-dark.png')
img_ol = decode_png(ORIG / 'review-light.png')
img_od = decode_png(ORIG / 'review-dark.png')

alpha_nl = sum(r[3::4].count(255) for r in img_nl['rows'])
alpha_nd = sum(r[3::4].count(255) for r in img_nd['rows'])
alpha_ol = sum(r[3::4].count(255) for r in img_ol['rows'])
alpha_od = sum(r[3::4].count(255) for r in img_od['rows'])
alpha_ok = all(a == img['w'] * img['h'] for a, img in ((alpha_nl, img_nl), (alpha_nd, img_nd), (alpha_ol, img_ol), (alpha_od, img_od)))
add('png_split_alpha_recheck', '两候选+两旧图 alpha 全 255（无半透明合成）', alpha_ok,
    {'non255': {'new_light': img_nl['w'] * img_nl['h'] - alpha_nl, 'new_dark': img_nd['w'] * img_nd['h'] - alpha_nd,
                'old_light': img_ol['w'] * img_ol['h'] - alpha_ol, 'old_dark': img_od['w'] * img_od['h'] - alpha_od}})

# 父提供的列像素（独立复现，不能只信父述）
parent_light = [(251, 229, 221), (251, 229, 221), (240, 143, 137), (229, 57, 53), (240, 143, 137), (251, 229, 221), (251, 229, 221)]
parent_dark = [(134, 170, 186), (134, 170, 186), (131, 95, 104), (128, 19, 22), (131, 95, 104), (134, 170, 186), (134, 170, 186)]
col_light = [rgb(img_nl, 350, y) for y in range(399, 406)]
col_dark = [rgb(img_nd, 350, y) for y in range(399, 406)]
col_repro = (col_light == parent_light and col_dark == parent_dark)


def adjudicate(img, bg, core, x0=334, x1=406, y0=399, y1=406, ex0=332, ex1=408, ey0=398, ey1=406):
    M = tuple((bg[i] + core[i]) / 2.0 for i in range(3))
    body_viol = []
    for y in range(y0, y1 + 1):
        for x in range(x0, x1 + 1):
            p = rgb(img, x, y)
            if p == bg or p == core or near(p, M, 1.0):
                continue
            body_viol.append((x, y, p))
    row_class = {}
    for y in range(y0, y1 + 1):
        row = [rgb(img, x, y) for x in range(x0, x1 + 1)]
        row_class[y] = {'pure_bg': row.count(bg), 'pure_core': row.count(core), 'mid': sum(1 for p in row if near(p, M, 1.0)), 'n': len(row)}
    core_rows = [y for y in range(y0 - 3, y1 + 4) if sum(1 for x in range(x0, x1 + 1) if rgb(img, x, y) == core) >= 0.5 * (x1 - x0 + 1)]
    ext_ok, ext_bad = True, []
    for y in range(ey0, ey1 + 1):
        for x in range(ex0, ex1 + 1):
            p = rgb(img, x, y)
            if p == bg:
                continue
            r, c = fit_mix(p, bg, core)
            if r > 2.0:
                ext_ok = False
                ext_bad.append((x, y, p, round(r, 2)))
    fringe = [(x, y, rgb(img, x, y)) for y in range(ey0, ey1 + 1) for x in (x0 - 1, x1 + 1) if rgb(img, x, y) != bg]
    fringe_fit = [(x, y, p, round(fit_mix(p, bg, core)[0], 2)) for x, y, p in fringe]
    fringe_ok = all(r <= 2.0 for _, _, _, r in fringe_fit)
    col_ok = all(rgb(img, x0 - 2, y) == bg and rgb(img, x1 + 2, y) == bg for y in range(ey0, ey1 + 1))
    dark_px = [(x, y) for y in range(ey0, ey1 + 1) for x in range(ex0, ex1 + 1) if max(rgb(img, x, y)) < 100]
    ring_ok = all(rgb(img, x, 400) == bg and rgb(img, x, 404) == bg for x in range(x0, x1 + 1))
    center_ok = all(rgb(img, x, 402) == core for x in range(x0, x1 + 1))
    ok = (not body_viol and ring_ok and center_ok and ext_ok and fringe_ok and col_ok and not dark_px
          and core_rows == [402] and row_class[401]['mid'] == row_class[401]['n'] and row_class[403]['mid'] == row_class[403]['n']
          and row_class[402]['pure_core'] == row_class[402]['n'])
    return {'ok': ok, 'body_violations': body_viol, 'row_class': row_class, 'core_rows': core_rows,
            'ext_band_violations': ext_bad, 'fringe_pixels': fringe_fit, 'columns_332_408_pure_bg': col_ok,
            'dark_max_lt_100_px': len(dark_px), 'ring_400_404_pure_bg': ring_ok, 'center_402_pure_core': center_ok}


aa_light = adjudicate(img_nl, (251, 229, 221), (229, 57, 53))
add('aa_probe_light_adjudicated_pass',
    '亮候选 x334..406/y399..406：邻1行=精确 50% 芯/底混合 73/73、中心纯芯、邻2行纯底、无第4色无深色；端部软边为芯↔底凸混合(≤0.73残差)',
    aa_light['ok'] and col_repro,
    {'core_rows': aa_light['core_rows'], 'row_401': aa_light['row_class'][401], 'row_402': aa_light['row_class'][402],
     'row_403': aa_light['row_class'][403], 'row_400_404': (aa_light['row_class'][400], aa_light['row_class'][404]),
     'body_viol': aa_light['body_violations'], 'ext_viol': aa_light['ext_band_violations'],
     'fringe': aa_light['fringe_pixels'], 'dark_px': aa_light['dark_max_lt_100_px'], 'col_reproduced_parent': col_repro})

aa_dark = adjudicate(img_nd, (134, 170, 186), (128, 19, 22))
add('aa_probe_dark_adjudicated_pass',
    '暗候选同窗口：邻1行=(131,95,104)=mean(801316,86AABA)±0.5 共 73/73、中心纯芯、邻2行纯底、无深色；端部软边为芯↔底凸混合',
    aa_dark['ok'] and col_repro,
    {'core_rows': aa_dark['core_rows'], 'row_401': aa_dark['row_class'][401], 'row_402': aa_dark['row_class'][402],
     'row_403': aa_dark['row_class'][403], 'row_400_404': (aa_dark['row_class'][400], aa_dark['row_class'][404]),
     'body_viol': aa_dark['body_violations'], 'ext_viol': aa_dark['ext_band_violations'],
     'fringe': aa_dark['fringe_pixels'], 'dark_px': aa_dark['dark_max_lt_100_px'], 'col_reproduced_parent': col_repro})


def negative_control(img, bg, core, casing, x0=334, x1=406):
    M = tuple((bg[i] + core[i]) / 2.0 for i in range(3))       # 修正判据唯一允许的“芯/底”混合
    Mc = tuple((core[i] + casing[i]) / 2.0 for i in range(3))  # 旧图实际：红/描边 50% 混合
    Mb = tuple((bg[i] + casing[i]) / 2.0 for i in range(3))    # 旧图实际：描边/底 50% 混合
    body_viol = [(x, y, rgb(img, x, y)) for y in (399, 400, 401, 402, 403, 404, 405, 406)
                 for x in range(x0, x1 + 1)
                 if rgb(img, x, y) != bg and rgb(img, x, y) != core and not near(rgb(img, x, y), M, 1.0)]
    ring_bad = [(x, y, rgb(img, x, y)) for y in (400, 404) for x in range(x0, x1 + 1) if rgb(img, x, y) != bg]
    rows_adj = [rgb(img, x, 401) for x in range(x0, x1 + 1)]
    rows_ring = [rgb(img, x, 400) for x in range(x0, x1 + 1)]
    ident_adj = sum(1 for p in rows_adj if near(p, Mc, 1.0))
    ident_ring = sum(1 for p in rows_ring if near(p, Mb, 1.0))
    core_rows = [y for y in range(396, 411) if sum(1 for x in range(x0, x1 + 1) if rgb(img, x, y) == core) >= 0.5 * (x1 - x0 + 1)]
    dark_px = sum(1 for y in range(396, 411) for x in range(x0, x1 + 1) if max(rgb(img, x, y)) < 100)
    rejected = len(body_viol) > 0 or len(ring_bad) > 0
    return {'rejected_by_corrected_criteria': rejected, 'violation_px': len(body_viol), 'ring_non_bg_px': len(ring_bad),
            'adjacent_rows_identified_as_red_over_casing': ident_adj, 'ring_rows_identified_as_casing_over_bg': ident_ring,
            'core_rows_found': core_rows, 'dark_max_lt_100_px': dark_px,
            'sample_violation': body_viol[:3], 'sample_ring': ring_bad[:2],
            'expected': {'violation_px': 4 * (x1 - x0 + 1), 'ring_non_bg_px': 2 * (x1 - x0 + 1)}}


neg_light = negative_control(img_ol, (193, 80, 36), (229, 57, 53), (20, 20, 43))   # 旧亮：底 #C15024、红 #E53935、描边 #14142B
add('negative_control_old_light_rejected',
    '旧亮图（真描边 #14142B）：同修正判据必须拒绝——邻1行=红/描边混合、邻2行=底/描边混合，均不在 {底,芯,芯底等权混合} 内',
    (neg_light['rejected_by_corrected_criteria'] and neg_light['violation_px'] == neg_light['expected']['violation_px']
     and neg_light['core_rows_found'] == [402]
     and neg_light['adjacent_rows_identified_as_red_over_casing'] == 73 and neg_light['ring_rows_identified_as_casing_over_bg'] == 73),
    neg_light)

neg_dark = negative_control(img_od, (134, 170, 186), (255, 105, 97), (0, 0, 0))    # 旧暗：底 #86AABA、红 #FF6961、描边 #000000
add('negative_control_old_dark_rejected',
    '旧暗图（真描边 #000000）：同修正判据必须拒绝——邻1/邻2行为红/黑、黑/底混合，且 146 个深色像素（max<100）',
    (neg_dark['rejected_by_corrected_criteria'] and neg_dark['violation_px'] == neg_dark['expected']['violation_px']
     and neg_dark['core_rows_found'] == [402] and neg_dark['dark_max_lt_100_px'] == 146
     and neg_dark['adjacent_rows_identified_as_red_over_casing'] == 73 and neg_dark['ring_rows_identified_as_casing_over_bg'] == 73),
    neg_dark)

# ---- 线几何：宽/中心 旧=新 ----
geo = {}
for tag, img, core in (('new_light', img_nl, (229, 57, 53)), ('old_light', img_ol, (229, 57, 53)),
                       ('new_dark', img_nd, (128, 19, 22)), ('old_dark', img_od, (255, 105, 97))):
    row402 = [x for x in range(img['w']) if rgb(img, x, 402) == core]
    rows_with_core = [y for y in range(img['h']) if any(rgb(img, x, y) == core for x in range(330, 412))]
    geo[tag] = {'row402_exact_core_range': (min(row402), max(row402), len(row402)),
                'rows_with_exact_core_330_412': rows_with_core,
                }
geo_ok = (all(geo[t]['row402_exact_core_range'] == (334, 406, 73) for t in geo)
          and all(geo[t]['rows_with_exact_core_330_412'] == [402] for t in geo))
# 端点列 333/407 在两代中均存在、332/408 均纯底
edge_ok = True
for tag, img, bg in (('new_light', img_nl, (251, 229, 221)), ('old_light', img_ol, (193, 80, 36)),
                     ('new_dark', img_nd, (134, 170, 186)), ('old_dark', img_od, (134, 170, 186))):
    edge_ok = edge_ok and all(rgb(img, 332, y) == bg and rgb(img, 408, y) == bg for y in range(398, 407))
    edge_ok = edge_ok and all(rgb(img, 333, y) != bg and rgb(img, 407, y) != bg for y in (401, 402, 403))
add('stroke_geometry_unchanged_old_vs_new',
    '红线几何两代一致：核心行 402 精确端点 (334,406)x73 四图相同；行结构 401/402/403；端部列 333/407 有贡献、332/408 纯底',
    geo_ok and edge_ok, {'geo': geo, 'edge_ok': edge_ok})

# ---- 单红线 / 无非线痕迹 ----
cnt = {}
cnt['new_light'] = {'E53935': count_pattern(img_nl, (229, 57, 53)), 'M50': count_pattern(img_nl, (240, 143, 137)),
                    'FBE5DD': count_pattern(img_nl, (251, 229, 221)), 'A8431A': count_pattern(img_nl, (168, 67, 26)),
                    'C15024': count_pattern(img_nl, (193, 80, 36)), '801316': count_pattern(img_nl, (128, 19, 22)),
                    'FF6961': count_pattern(img_nl, (255, 105, 97))}
cnt['new_dark'] = {'801316': count_pattern(img_nd, (128, 19, 22)), 'M50': count_pattern(img_nd, (131, 95, 104)),
                   '86AABA': count_pattern(img_nd, (134, 170, 186)), 'E53935': count_pattern(img_nd, (229, 57, 53)),
                   'FF6961': count_pattern(img_nd, (255, 105, 97))}
rows_with_nl_core = [y for y in range(img_nl['h']) if any(rgb(img_nl, x, y) == (229, 57, 53) for x in range(0, img_nl['w'], 1))]
rows_with_nd_core = [y for y in range(img_nd['h']) if any(rgb(img_nd, x, y) == (128, 19, 22) for x in range(0, img_nd['w'], 1))]
rows_with_nl_m50 = [y for y in range(img_nl['h']) if any(rgb(img_nl, x, y) == (240, 143, 137) for x in range(0, img_nl['w'], 1))]
rows_with_nd_m50 = [y for y in range(img_nd['h']) if any(rgb(img_nd, x, y) == (131, 95, 104) for x in range(0, img_nd['w'], 1))]
single_line_ok = (cnt['new_light']['E53935'] == 73 and cnt['new_light']['M50'] == 146 and cnt['new_light']['801316'] == 0
                  and cnt['new_light']['FF6961'] == 0 and cnt['new_dark']['801316'] == 73 and cnt['new_dark']['M50'] == 146
                  and cnt['new_dark']['E53935'] == 0 and cnt['new_dark']['FF6961'] == 0
                  and rows_with_nl_core == [402] and rows_with_nd_core == [402]
                  and rows_with_nl_m50 == [401, 403] and rows_with_nd_m50 == [401, 403])
prior_counts_equal = (cnt['new_light']['FBE5DD'] == raw['evidence']['pixel_probe']['counts_light']['FBE5DD']
                      and cnt['new_light']['A8431A'] == raw['evidence']['pixel_probe']['counts_light']['A8431A']
                      and cnt['new_light']['C15024'] == raw['evidence']['pixel_probe']['counts_light']['C15024']
                      and cnt['new_dark']['86AABA'] == raw['evidence']['pixel_probe']['counts_dark']['86AABA'])
add('single_line_no_extra_marks',
    '候选两图整幅仅有唯一一条红线：精确芯色 73px 仅位于 y=402；等权混合 146px 仅位于 y=401/403；无 #801316/#FF6961 残留；计数与前置 run 全等',
    single_line_ok and prior_counts_equal, {'counts': cnt, 'rows_nl_core': rows_with_nl_core, 'rows_nd_core': rows_with_nd_core,
                                            'rows_nl_m50': rows_with_nl_m50, 'rows_nd_m50': rows_with_nd_m50,
                                            'counts_equal_prior': prior_counts_equal})

# ---- 退出快照 ----
exit_rows = snapshot()
exit_ok = (all(r['size_ok'] and r['sha_ok'] for r in exit_rows)
           and all(a['actual_sha256'] == b['actual_sha256'] for a, b in zip(entry, exit_rows))
           and all(a['actual_sha256'] == b['actual_sha256'] for a, b in zip(raw['entry_snapshot'], exit_rows)))
add('exit_snapshot_no_input_drift',
    '38 固定输入自本轮入口到退出（并对比前任 run 快照）哈希全等；本轮未写任何输入',
    exit_ok, {'files': len(exit_rows), 'changed_vs_entry': [a['path'] for a, b in zip(entry, exit_rows) if a['actual_sha256'] != b['actual_sha256']],
              'changed_vs_prior_run': [a['path'] for a, b in zip(raw['entry_snapshot'], exit_rows) if a['actual_sha256'] != b['actual_sha256']]})

# ---------- 写 JSON ----------
failed = [c for c in checks if not c['pass']]
out = {
    'generated_at': datetime.datetime.now().isoformat(timespec='seconds'),
    'script': {'path': str(Path(__file__).resolve()), 'sha256': sha256_file(__file__), 'bytes': Path(__file__).stat().st_size},
    'scope_note': ('recovery 续审补充：独立复核 2026-10-16 局部静态候选。A=原 15 项轻量复算；'
                   'B=两个 AA 像素探针裁定 + 旧带描边两图负对照 + 线几何 + 单红线。'
                   '不覆盖：动态任意底/合成/色觉/性能/App 实现/相邻算法。判据修正不改变用户要求，'
                   '旧图负对照证明真描边仍被拒绝。'),
    'adjudication': {
        'question': '两个 AA 像素探针失败：探针误判还是图片真描边？原“邻1行必须纯底”vs 修正“邻1行仅允许芯/底合法同权混合、邻2行回底、中心纯芯、无额外深色”。',
        'verdict': '探针误判（假阴性）：新图邻1行为核心色与真实底的精确 50% 等权混合，中心纯芯、邻2行纯底、无任何第4色/深色；'
                   '修正判据不削弱——旧带描边两图在完全相同判据下均被拒绝（邻1/邻2行系红×描边、描边×底混合）。',
        'discriminating_rows': '旧图与候选的 AA 结构（0.5/1/0.5）完全相同，唯一差异=邻1/邻2行的下层颜色：旧=描边(#14142B/#000000)，新=纯底。',
    },
    'inputs': {
        'new_light_png': {'path': str(CFB / 'review-light.png'), 'sha256': hdr_l['sha256'], 'bytes': hdr_l['bytes']},
        'new_dark_png': {'path': str(CFB / 'review-dark.png'), 'sha256': hdr_d['sha256'], 'bytes': hdr_d['bytes']},
        'old_light_png': {'path': str(ORIG / 'review-light.png'), 'sha256': sha256_file(ORIG / 'review-light.png'), 'bytes': (ORIG / 'review-light.png').stat().st_size},
        'old_dark_png': {'path': str(ORIG / 'review-dark.png'), 'sha256': sha256_file(ORIG / 'review-dark.png'), 'bytes': (ORIG / 'review-dark.png').stat().st_size},
        'raw_checks': {'path': str(REC / 'raw-checks.json'), 'sha256': sha256_file(REC / 'raw-checks.json')},
        'prior_script': {'path': str(REC / 'verify_scoped_review.py'), 'sha256': rec_script_sha},
        'fixed_inputs': {'path': str(CFB / 'review-fixed-inputs.json'), 'sha256': sha256_file(CFB / 'review-fixed-inputs.json')},
        'board_new': {'path': str(CFB / 'board-data.json'), 'sha256': sha256_file(CFB / 'board-data.json')},
        'palette_new': {'path': str(CFB / 'course-palette-r2.1.json'), 'sha256': sha256_file(CFB / 'course-palette-r2.1.json')},
    },
    'entry_snapshot': entry,
    'exit_snapshot': exit_rows,
    'checks': checks,
    'failed_count': len(failed),
    'failed_ids': [c['id'] for c in failed],
    'evidence': {
        'aa_light': aa_light, 'aa_dark': aa_dark,
        'negative_control_old_light': neg_light, 'negative_control_old_dark': neg_dark,
        'stroke_geometry': geo, 'counts': cnt,
        'parent_column_reproduced': {'light_x350_y399_405': [list(p) for p in col_light], 'dark_x350_y399_405': [list(p) for p in col_dark]},
        'ps1': {'forward': ps_recon, 'reverse': ps_rev},
        'board_diff_count': len(board_diffs), 'palette_diff_count': len(pal_diffs),
        'pairs94_mismatch': pair_mism, 'line26_mismatch': line_mism,
    },
}
RESULT.write_text(json.dumps(out, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
print('RESULT_WRITTEN {} bytes={} sha256={}'.format(RESULT, RESULT.stat().st_size, sha256_file(RESULT)), flush=True)
print('SUMMARY checks={} failed={} failed_ids={}'.format(len(checks), len(failed), [c['id'] for c in failed]), flush=True)
