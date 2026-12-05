import { RouteRecordRaw } from 'vue-router'
import { Layout } from '@/router/constant'
import { LibraryOutline } from '@vicons/ionicons5'
import { renderIconWithProps } from '@/utils/index'
import { RoleEnum } from '@/enums/roleEnum'

const routes: Array<RouteRecordRaw> = [
  {
    path: '/knowledge-base',
    name: 'KnowledgeBase',
    redirect: '/knowledge-base/list',
    component: Layout,
    meta: {
      title: 'route.knowledgeBaseManagement',
      icon: renderIconWithProps(LibraryOutline, { size: 20 }),
      sort: 3,
      roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
    },
    children: [
      {
        path: 'list',
        name: 'KnowledgeBaseList',
        meta: {
          title: 'route.knowledgeBaseList',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/knowledge-base/index.vue'),
      },
      {
        path: 'documents',
        name: 'KnowledgeBaseDocuments',
        meta: {
          title: 'route.knowledgeBaseDocuments',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/knowledge-base/documents.vue'),
      },
      {
        path: 'detail/:kbUuid',
        name: 'KnowledgeBaseDetail',
        meta: {
          title: 'route.knowledgeBaseDetail',
          hidden: true,
          activeMenu: 'KnowledgeBaseList',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/knowledge-base/documents.vue'),
      },
      {
        path: 'document/:docUuid/detail',
        name: 'KnowledgeBaseDocumentDetail',
        meta: {
          title: 'route.knowledgeBaseDocumentDetail',
          hidden: true,
          activeMenu: 'KnowledgeBaseList',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/knowledge-base/document-detail.vue'),
      },
      {
        path: 'document/:docUuid/graph',
        name: 'KnowledgeBaseDocumentGraph',
        meta: {
          title: 'route.knowledgeBaseDocumentGraph',
          hidden: true,
          activeMenu: 'KnowledgeBaseList',
          roles: [RoleEnum.ADMIN, RoleEnum.OPERATOR],
        },
        component: () => import('@/views/knowledge-base/document-graph.vue'),
      },
    ],
  },
]

export default routes
