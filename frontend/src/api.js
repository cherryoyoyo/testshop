export async function api(path, method = 'GET', body) {
  const headers = { 'X-Earth-Request': '1' }
  if (body !== undefined && !(body instanceof FormData)) {
    headers['Content-Type'] = 'application/json'
    body = JSON.stringify(body)
  }
  const response = await fetch('/api' + path, { method, headers, body })
  if (response.status === 401 && !['/auth/login', '/auth/line', '/auth/logout'].includes(path)) {
    window.dispatchEvent(new Event('shop-session-ended'))
  }
  const payload = await response.text()
  let json
  try { json = payload ? JSON.parse(payload) : undefined } catch { json = undefined }
  if (!response.ok) throw new Error(json?.message || (response.status === 413 ? '照片最大為 20 MB' : '處理失敗，請稍後再試'))
  return json
}

export const money = value => 'NT$ ' + Number(value).toLocaleString('zh-TW')

export const statuses = {
  PLACED: '已下單', WAITING: '已接單未付款', PREPARING: '已付款待出貨',
  SHIPPED: '已出貨', COMPLETED: '已完成訂單', CANCELLED: '已取消',
}
