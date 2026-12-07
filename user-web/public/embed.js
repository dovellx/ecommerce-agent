/**
 * Antigravity E-Commerce Customer Service Embeddable Floating Widget (v1.0)
 *
 * Usage:
 * <script src="https://your-cs-host/embed.js"
 *   data-cs-url="https://your-cs-host/#/widget"
 *   data-buyer-id="BUYER_1001"
 *   data-product-uuid=""
 *   data-order-no=""
 *   data-title="在线客服"
 *   data-theme-color="#2563eb"
 *   data-position="bottom-right"
 *   data-auto-open="false"></script>
 *
 * JS API:
 *   window.AgyCsWidget.open()
 *   window.AgyCsWidget.close()
 *   window.AgyCsWidget.toggle()
 *   window.AgyCsWidget.setContext({ buyerId, nickname, productUuid, orderNo })
 *   window.AgyCsWidget.sendPrompt(text, { productUuid, orderNo })
 *   window.AgyCsWidget.destroy()
 */
(function (window, document) {
  'use strict'

  if (window.AgyCsWidget && window.AgyCsWidget._initialized)
    return

  var HOST_SOURCE = 'agy-cs-host'
  var WIDGET_SOURCE = 'agy-cs-widget'

  function findCurrentScript() {
    if (document.currentScript)
      return document.currentScript
    var scripts = document.getElementsByTagName('script')
    for (var i = scripts.length - 1; i >= 0; i--) {
      if (scripts[i].src && scripts[i].src.indexOf('embed.js') !== -1)
        return scripts[i]
    }
    return null
  }

  function resolveDefaultWidgetUrl(scriptEl) {
    if (scriptEl && scriptEl.src) {
      try {
        var u = new URL(scriptEl.src, window.location.href)
        return u.origin + '/#/widget'
      }
      catch (e) {
        // fallback below
      }
    }
    return window.location.origin + '/#/widget'
  }

  var state = {
    config: null,
    isOpen: false,
    isReady: false,
    unreadCount: 0,
    pendingMessages: [],
    container: null,
    panel: null,
    iframe: null,
    launcher: null,
    badge: null,
  }

  function buildIframeSrc(cfg) {
    var base = cfg.csUrl || resolveDefaultWidgetUrl(null)
    var params = []
    if (cfg.buyerId)
      params.push('buyerId=' + encodeURIComponent(cfg.buyerId))
    if (cfg.nickname)
      params.push('nickname=' + encodeURIComponent(cfg.nickname))
    if (cfg.productUuid)
      params.push('productUuid=' + encodeURIComponent(cfg.productUuid))
    if (cfg.orderNo)
      params.push('orderNo=' + encodeURIComponent(cfg.orderNo))
    if (cfg.title)
      params.push('title=' + encodeURIComponent(cfg.title))
    if (cfg.themeColor)
      params.push('themeColor=' + encodeURIComponent(cfg.themeColor))
    if (params.length === 0)
      return base
    return base + (base.indexOf('?') === -1 ? '?' : '&') + params.join('&')
  }

  function postToWidget(type, payload) {
    var msg = { source: HOST_SOURCE, type: type, payload: payload || {} }
    if (!state.iframe || !state.iframe.contentWindow || !state.isReady) {
      state.pendingMessages.push(msg)
      return
    }
    state.iframe.contentWindow.postMessage(msg, '*')
  }

  function flushPendingMessages() {
    if (!state.iframe || !state.iframe.contentWindow)
      return
    while (state.pendingMessages.length > 0) {
      var msg = state.pendingMessages.shift()
      state.iframe.contentWindow.postMessage(msg, '*')
    }
  }

  function updateBadge() {
    if (!state.badge)
      return
    if (state.unreadCount > 0 && !state.isOpen) {
      state.badge.textContent = state.unreadCount > 99 ? '99+' : String(state.unreadCount)
      state.badge.style.display = 'flex'
    }
    else {
      state.badge.style.display = 'none'
    }
  }

  function applyVisibility() {
    if (!state.panel)
      return
    state.panel.style.display = state.isOpen ? 'block' : 'none'
    if (state.isOpen) {
      state.unreadCount = 0
      updateBadge()
    }
  }

  function onWindowMessage(event) {
    var data = event.data
    if (!data || typeof data !== 'object' || data.source !== WIDGET_SOURCE)
      return
    if (data.type === 'CS_WIDGET_READY') {
      state.isReady = true
      flushPendingMessages()
    }
    else if (data.type === 'CS_WIDGET_CLOSE') {
      api.close()
    }
    else if (data.type === 'CS_WIDGET_UNREAD') {
      if (!state.isOpen) {
        state.unreadCount += Number(data.payload && data.payload.count) || 1
        updateBadge()
      }
    }
  }

  function mount(cfg) {
    api.destroy()
    state.config = cfg
    var isLeft = cfg.position === 'bottom-left'
    var color = cfg.themeColor || '#2563eb'
    var zIndex = Number(cfg.zIndex) || 99999

    var container = document.createElement('div')
    container.id = 'agy-cs-widget-root'
    container.style.position = 'fixed'
    container.style.bottom = '24px'
    container.style[isLeft ? 'left' : 'right'] = '24px'
    container.style.zIndex = String(zIndex)
    container.style.fontFamily = '-apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif'

    var panel = document.createElement('div')
    panel.style.display = 'none'
    panel.style.width = cfg.width || '390px'
    panel.style.height = cfg.height || '620px'
    panel.style.maxWidth = 'calc(100vw - 32px)'
    panel.style.maxHeight = 'calc(100vh - 104px)'
    panel.style.marginBottom = '14px'
    panel.style.borderRadius = '16px'
    panel.style.overflow = 'hidden'
    panel.style.boxShadow = '0 16px 48px rgba(15, 23, 42, 0.22)'
    panel.style.border = '1px solid rgba(148, 163, 184, 0.28)'
    panel.style.background = '#ffffff'

    var iframe = document.createElement('iframe')
    iframe.src = buildIframeSrc(cfg)
    iframe.title = cfg.title || '在线客服'
    iframe.allow = 'microphone; clipboard-write'
    iframe.style.width = '100%'
    iframe.style.height = '100%'
    iframe.style.border = 'none'
    panel.appendChild(iframe)

    var launcher = document.createElement('button')
    launcher.type = 'button'
    launcher.setAttribute('aria-label', cfg.title || '在线客服')
    launcher.style.position = 'relative'
    launcher.style.display = 'inline-flex'
    launcher.style.alignItems = 'center'
    launcher.style.justifyContent = 'center'
    launcher.style.gap = '8px'
    launcher.style.height = '52px'
    launcher.style.padding = '0 20px'
    launcher.style.borderRadius = '9999px'
    launcher.style.border = 'none'
    launcher.style.cursor = 'pointer'
    launcher.style.background = color
    launcher.style.color = '#ffffff'
    launcher.style.fontSize = '14px'
    launcher.style.fontWeight = '600'
    launcher.style.boxShadow = '0 10px 28px rgba(37, 99, 235, 0.35)'
    launcher.style.float = isLeft ? 'left' : 'right'
    launcher.textContent = '💬 ' + (cfg.launcherText || cfg.title || '在线客服')
    launcher.onclick = function () {
      api.toggle()
    }

    var badge = document.createElement('span')
    badge.style.display = 'none'
    badge.style.position = 'absolute'
    badge.style.top = '-6px'
    badge.style.right = '-6px'
    badge.style.minWidth = '20px'
    badge.style.height = '20px'
    badge.style.padding = '0 5px'
    badge.style.borderRadius = '9999px'
    badge.style.background = '#ef4444'
    badge.style.color = '#ffffff'
    badge.style.fontSize = '11px'
    badge.style.fontWeight = '700'
    badge.style.alignItems = 'center'
    badge.style.justifyContent = 'center'
    launcher.appendChild(badge)

    container.appendChild(panel)
    container.appendChild(launcher)
    document.body.appendChild(container)

    state.container = container
    state.panel = panel
    state.iframe = iframe
    state.launcher = launcher
    state.badge = badge
    state.isReady = false

    window.addEventListener('message', onWindowMessage)
    if (cfg.autoOpen)
      api.open()
  }

  var api = {
    _initialized: true,
    init: function (options) {
      var opts = options || {}
      var cfg = {
        csUrl: opts.csUrl || resolveDefaultWidgetUrl(null),
        buyerId: opts.buyerId || '',
        nickname: opts.nickname || '',
        productUuid: opts.productUuid || '',
        orderNo: opts.orderNo || '',
        title: opts.title || '小智电商客服',
        launcherText: opts.launcherText || opts.title || '在线客服',
        themeColor: opts.themeColor || '#2563eb',
        position: opts.position === 'bottom-left' ? 'bottom-left' : 'bottom-right',
        width: opts.width || '390px',
        height: opts.height || '620px',
        zIndex: opts.zIndex || 99999,
        autoOpen: Boolean(opts.autoOpen),
      }
      if (document.body)
        mount(cfg)
      else
        document.addEventListener('DOMContentLoaded', function () { mount(cfg) })
      return api
    },
    open: function () {
      state.isOpen = true
      applyVisibility()
    },
    close: function () {
      state.isOpen = false
      applyVisibility()
    },
    toggle: function () {
      state.isOpen = !state.isOpen
      applyVisibility()
    },
    setContext: function (ctx) {
      postToWidget('CS_WIDGET_SET_CONTEXT', ctx || {})
    },
    sendPrompt: function (text, extraCtx) {
      api.open()
      var payload = Object.assign({}, extraCtx || {}, { text: text })
      postToWidget('CS_WIDGET_SEND_PROMPT', payload)
    },
    destroy: function () {
      window.removeEventListener('message', onWindowMessage)
      if (state.container && state.container.parentNode)
        state.container.parentNode.removeChild(state.container)
      state.container = null
      state.panel = null
      state.iframe = null
      state.launcher = null
      state.badge = null
      state.isReady = false
      state.isOpen = false
    },
  }

  window.AgyCsWidget = api

  var scriptEl = findCurrentScript()
  if (scriptEl && scriptEl.getAttribute('data-manual-init') !== 'true') {
    api.init({
      csUrl: scriptEl.getAttribute('data-cs-url') || resolveDefaultWidgetUrl(scriptEl),
      buyerId: scriptEl.getAttribute('data-buyer-id') || '',
      nickname: scriptEl.getAttribute('data-nickname') || '',
      productUuid: scriptEl.getAttribute('data-product-uuid') || '',
      orderNo: scriptEl.getAttribute('data-order-no') || '',
      title: scriptEl.getAttribute('data-title') || '小智电商客服',
      launcherText: scriptEl.getAttribute('data-launcher-text') || '',
      themeColor: scriptEl.getAttribute('data-theme-color') || '#2563eb',
      position: scriptEl.getAttribute('data-position') || 'bottom-right',
      width: scriptEl.getAttribute('data-width') || '390px',
      height: scriptEl.getAttribute('data-height') || '620px',
      autoOpen: scriptEl.getAttribute('data-auto-open') === 'true',
    })
  }
})(window, document)
