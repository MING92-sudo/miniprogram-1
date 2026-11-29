// note / 权限标签的展示拆分：权限码（如 user:create）不再常驻界面，收进 title 悬停提示；
// 权限码之后的中文说明继续显示，纯文案原样返回。仅影响展示，权限判定仍由后端权威。
const PERM_RE = /^[a-z][a-z_]*:[a-z][a-z_]*\b/

export function splitPermNote(note) {
  const raw = String(note || '').trim()
  if (!raw || !PERM_RE.test(raw)) return { perm: '', hint: raw }
  const perm = raw.match(PERM_RE)[0]
  const hint = raw.slice(perm.length).replace(/^[\s·]+/, '').trim()
  return { perm, hint }
}
