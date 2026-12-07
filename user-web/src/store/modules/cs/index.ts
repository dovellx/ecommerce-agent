import { defineStore } from 'pinia'
import csApi, {
  type CsBotPublicInfo,
  type CsDemoBuyer,
  type CsSessionInfo,
  type CsVisitorInfo,
} from '@/api/cs'

export interface CsStoreState {
  initialized: boolean
  visitorToken: string
  visitor: CsVisitorInfo | null
  demoBuyers: CsDemoBuyer[]
  bot: CsBotPublicInfo | null
  sessions: CsSessionInfo[]
  activeSession: CsSessionInfo | null
  contextProductUuid: string
  contextProductTitle: string
  contextOrderNo: string
}

export const useCsStore = defineStore('cs-store', {
  state: (): CsStoreState => ({
    initialized: false,
    visitorToken: csApi.getStoredVisitorToken(),
    visitor: null,
    demoBuyers: [],
    bot: null,
    sessions: [],
    activeSession: null,
    contextProductUuid: '',
    contextProductTitle: '',
    contextOrderNo: '',
  }),

  actions: {
    async bootstrap(options?: {
      channel?: 'WEB' | 'WIDGET'
      externalBuyerId?: string
      nickname?: string
      productUuid?: string
      orderNo?: string
    }) {
      const existingToken = csApi.getStoredVisitorToken()
      const authRes = await csApi.issueOrResumeVisitor({
        visitorToken: existingToken || undefined,
        externalBuyerId: options?.externalBuyerId || undefined,
        nickname: options?.nickname || undefined,
        channel: options?.channel || 'WEB',
      })
      if (authRes.success && authRes.data) {
        this.visitor = authRes.data
        if (authRes.data.visitorToken) {
          this.visitorToken = authRes.data.visitorToken
          csApi.saveVisitorToken(authRes.data.visitorToken)
        }
      }

      const [botRes, buyersRes, sessRes] = await Promise.all([
        csApi.getDefaultBot().catch(() => null),
        csApi.listDemoBuyers().catch(() => null),
        csApi.listSessions(undefined, 1, 20).catch(() => null),
      ])
      if (botRes?.success)
        this.bot = botRes.data
      if (buyersRes?.success)
        this.demoBuyers = buyersRes.data || []
      if (sessRes?.success)
        this.sessions = sessRes.data?.records || []

      if (options?.productUuid)
        this.contextProductUuid = options.productUuid
      if (options?.orderNo)
        this.contextOrderNo = options.orderNo

      // Resume most recent non-closed session, or create a fresh one
      const openSession = this.sessions.find(s => s.status !== 'CLOSED')
      if (openSession) {
        this.activeSession = openSession
      } else {
        await this.startNewSession({
          contextProductUuid: this.contextProductUuid,
          contextOrderNo: this.contextOrderNo,
        })
      }
      this.initialized = true
    },

    async switchBuyer(externalBuyerId: string, nickname?: string) {
      const res = await csApi.bindBuyer({ externalBuyerId, nickname })
      if (res.success && res.data)
        this.visitor = res.data
      return res
    },

    async startNewSession(params?: {
      title?: string
      contextProductUuid?: string
      contextOrderNo?: string
    }) {
      const res = await csApi.createSession({
        botUuid: this.bot?.uuid,
        title: params?.title,
        contextProductUuid: params?.contextProductUuid || this.contextProductUuid || undefined,
        contextOrderNo: params?.contextOrderNo || this.contextOrderNo || undefined,
      })
      if (res.success && res.data) {
        this.activeSession = res.data
        this.sessions = [res.data, ...this.sessions.filter(s => s.uuid !== res.data.uuid)]
      }
      return res
    },

    async refreshSessions() {
      const res = await csApi.listSessions(undefined, 1, 20)
      if (res.success)
        this.sessions = res.data?.records || []
    },

    setActiveSession(session: CsSessionInfo) {
      this.activeSession = session
      const idx = this.sessions.findIndex(s => s.uuid === session.uuid)
      if (idx >= 0)
        this.sessions.splice(idx, 1, session)
      else
        this.sessions.unshift(session)
    },

    setContextProduct(productUuid: string, title = '') {
      this.contextProductUuid = productUuid
      this.contextProductTitle = title
    },

    setContextOrder(orderNo: string) {
      this.contextOrderNo = orderNo
    },

    clearContext() {
      this.contextProductUuid = ''
      this.contextProductTitle = ''
      this.contextOrderNo = ''
    },
  },
})
