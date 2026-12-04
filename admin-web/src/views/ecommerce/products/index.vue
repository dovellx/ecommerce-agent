<template>
  <n-card :bordered="false" class="proCard">
    <BasicForm @register="register" @submit="handleSubmit" @reset="handleReset" />

    <BasicTable
      ref="actionRef"
      :columns="columns"
      :request="loadDataTable"
      :row-key="(row: EcProductData) => row.uuid"
      :actionColumn="actionColumn"
      :scroll-x="1400"
    >
      <template #tableTitle>
        <n-button type="primary" @click="handleCreate">
          <template #icon>
            <n-icon>
              <PlusOutlined />
            </n-icon>
          </template>
          {{ t('common.create') }}
        </n-button>
      </template>
    </BasicTable>

    <!-- 新建 / 编辑商品弹窗 -->
    <n-modal
      v-model:show="showEditModal"
      :show-icon="false"
      preset="dialog"
      :title="editForm.uuid ? t('common.edit') : t('common.create')"
      class="min-w-[660px]"
    >
      <n-form
        ref="formRef"
        :model="editForm"
        :rules="formRules"
        label-placement="left"
        :label-width="130"
        class="py-4"
      >
        <n-form-item :label="t('ecommerce.spuCode')" path="spuCode">
          <n-input
            v-model:value="editForm.spuCode"
            :placeholder="t('ecommerce.spuCodePlaceholder')"
          />
        </n-form-item>
        <n-form-item :label="t('ecommerce.productTitle')" path="title">
          <n-input
            v-model:value="editForm.title"
            :placeholder="t('ecommerce.productTitlePlaceholder')"
          />
        </n-form-item>
        <n-form-item :label="t('ecommerce.category')" path="category">
          <n-select
            v-model:value="editForm.category"
            :options="categoryOpts"
            :placeholder="t('ecommerce.categoryPlaceholder')"
          />
        </n-form-item>
        <n-form-item :label="t('ecommerce.brand')" path="brand">
          <n-input v-model:value="editForm.brand" :placeholder="t('ecommerce.brandPlaceholder')" />
        </n-form-item>
        <n-grid :cols="2" :x-gap="16">
          <n-form-item-gi :label="t('ecommerce.price')" path="price">
            <n-input-number v-model:value="editForm.price" :min="0" :precision="2" class="w-full" />
          </n-form-item-gi>
          <n-form-item-gi :label="t('ecommerce.originalPrice')" path="originalPrice">
            <n-input-number
              v-model:value="editForm.originalPrice"
              :min="0"
              :precision="2"
              class="w-full"
            />
          </n-form-item-gi>
        </n-grid>
        <n-grid :cols="2" :x-gap="16">
          <n-form-item-gi :label="t('ecommerce.stock')" path="stock">
            <n-input-number v-model:value="editForm.stock" :min="0" :precision="0" class="w-full" />
          </n-form-item-gi>
          <n-form-item-gi :label="t('common.status')" path="status">
            <n-select v-model:value="editForm.status" :options="statusOpts" />
          </n-form-item-gi>
        </n-grid>
        <n-grid :cols="2" :x-gap="16">
          <n-form-item-gi :label="t('ecommerce.support7DayReturn')" path="support7dayReturn">
            <n-switch v-model:value="editForm.support7dayReturn" />
          </n-form-item-gi>
          <n-form-item-gi :label="t('ecommerce.warrantyMonths')" path="warrantyMonths">
            <n-input-number
              v-model:value="editForm.warrantyMonths"
              :min="0"
              :precision="0"
              class="w-full"
            />
          </n-form-item-gi>
        </n-grid>
        <n-form-item :label="t('ecommerce.returnCondition')" path="returnCondition">
          <n-input v-model:value="editForm.returnCondition" />
        </n-form-item>
        <n-form-item :label="t('ecommerce.policyNotes')" path="policyNotes">
          <n-input v-model:value="editForm.policyNotes" />
        </n-form-item>
        <n-form-item :label="t('ecommerce.imageUrl')" path="imageUrl">
          <n-input v-model:value="editForm.imageUrl" />
        </n-form-item>
        <n-form-item :label="t('ecommerce.highlights')" path="highlights">
          <n-input
            v-model:value="editForm.highlights"
            type="textarea"
            :rows="3"
            :placeholder="t('ecommerce.highlightsPlaceholder')"
          />
        </n-form-item>
      </n-form>
      <template #action>
        <n-space>
          <n-button @click="showEditModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="saving" @click="confirmSave">{{
            t('common.save')
          }}</n-button>
        </n-space>
      </template>
    </n-modal>

    <!-- SKU 与库存快捷编辑弹窗 -->
    <n-modal
      v-model:show="showInventoryModal"
      :show-icon="false"
      preset="dialog"
      :title="t('ecommerce.inventoryTitle')"
      class="min-w-[760px]"
    >
      <div v-if="inventoryProduct" class="py-2">
        <div class="mb-3 flex items-center justify-between">
          <div>
            <div class="font-medium text-base">{{ inventoryProduct.title }}</div>
            <div class="text-xs text-gray-500">{{ inventoryProduct.spuCode }}</div>
          </div>
          <n-select
            v-model:value="inventoryForm.status"
            :options="statusOpts"
            style="width: 140px"
          />
        </div>

        <n-table :bordered="true" :single-line="false" size="small">
          <thead>
            <tr>
              <th>{{ t('ecommerce.skuCode') }}</th>
              <th>{{ t('ecommerce.skuName') }}</th>
              <th style="width: 140px">{{ t('ecommerce.price') }}</th>
              <th style="width: 130px">{{ t('ecommerce.skuStock') }}</th>
              <th style="width: 140px">{{ t('common.status') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="sku in inventoryForm.skus" :key="sku.skuUuid">
              <td>{{ sku.skuCode }}</td>
              <td>{{ sku.skuName }}</td>
              <td>
                <n-input-number v-model:value="sku.price" :min="0" :precision="2" size="small" />
              </td>
              <td>
                <n-input-number v-model:value="sku.stock" :min="0" :precision="0" size="small" />
              </td>
              <td>
                <n-select v-model:value="sku.status" :options="statusOpts" size="small" />
              </td>
            </tr>
          </tbody>
        </n-table>
      </div>
      <template #action>
        <n-space>
          <n-button @click="showInventoryModal = false">{{ t('common.cancel') }}</n-button>
          <n-button type="primary" :loading="savingInventory" @click="confirmInventorySave">
            {{ t('common.save') }}
          </n-button>
        </n-space>
      </template>
    </n-modal>
  </n-card>
</template>

<script lang="ts" setup>
  import { h, reactive, ref } from 'vue'
  import { type FormRules, useDialog } from 'naive-ui'
  import { PlusOutlined } from '@vicons/antd'
  import { BasicTable, TableAction } from '@/components/Table'
  import { BasicForm, FormSchema, useForm } from '@/components/Form/index'
  import ecommerceApi, { EcProductData } from '@/api/ecommerce'
  import { getColumns } from './columns'
  import { t } from '@/locales'

  const columns = getColumns()
  const dialog = useDialog()
  const actionRef = ref()
  const formRef: any = ref(null)

  const showEditModal = ref(false)
  const saving = ref(false)
  const showInventoryModal = ref(false)
  const savingInventory = ref(false)
  const inventoryProduct = ref<EcProductData | null>(null)

  const categoryOpts = [
    { label: t('ecommerce.catDigital'), value: 'DIGITAL' },
    { label: t('ecommerce.catApparel'), value: 'APPAREL' },
    { label: t('ecommerce.catHome'), value: 'HOME' },
    { label: t('ecommerce.catFresh'), value: 'FRESH' },
    { label: t('ecommerce.catBeauty'), value: 'BEAUTY' },
    { label: t('ecommerce.catOther'), value: 'OTHER' },
  ]

  const statusOpts = [
    { label: t('ecommerce.statusOnSale'), value: 'ON_SALE' },
    { label: t('ecommerce.statusOutOfStock'), value: 'OUT_OF_STOCK' },
    { label: t('ecommerce.statusOffShelf'), value: 'OFF_SHELF' },
  ]

  const editForm = reactive({
    uuid: '',
    spuCode: '',
    title: '',
    category: 'DIGITAL',
    brand: '',
    price: 0,
    originalPrice: 0,
    stock: 0,
    status: 'ON_SALE',
    support7dayReturn: true,
    warrantyMonths: 12,
    returnCondition: '',
    policyNotes: '',
    imageUrl: '',
    highlights: '',
  })

  interface EditableSkuRow {
    skuUuid: string
    skuCode: string
    skuName: string
    price: number
    stock: number
    status: string
  }

  const inventoryForm = reactive({
    status: 'ON_SALE',
    skus: [] as EditableSkuRow[],
  })

  const formRules: FormRules = {
    title: {
      required: true,
      trigger: ['blur', 'input'],
      message: () => t('ecommerce.productTitlePlaceholder'),
    },
    category: {
      required: true,
      trigger: ['blur', 'change'],
      message: () => t('ecommerce.categoryPlaceholder'),
    },
  }

  const schemas: FormSchema[] = [
    {
      field: 'keyword',
      component: 'NInput',
      label: t('ecommerce.keyword'),
      componentProps: {
        placeholder: t('ecommerce.keywordPlaceholder'),
      },
    },
    {
      field: 'category',
      component: 'NSelect',
      label: t('ecommerce.category'),
      componentProps: {
        placeholder: t('ecommerce.categoryPlaceholder'),
        options: categoryOpts,
        clearable: true,
      },
    },
    {
      field: 'status',
      component: 'NSelect',
      label: t('common.status'),
      componentProps: {
        placeholder: t('form.pleaseSelect'),
        options: statusOpts,
        clearable: true,
      },
    },
  ]

  const [register, { getFieldsValue }] = useForm({
    gridProps: { cols: '1 s:1 m:2 l:3 xl:4 2xl:4' },
    labelWidth: 90,
    schemas,
  })

  const actionColumn = reactive({
    width: 240,
    title: t('common.action'),
    key: 'action',
    fixed: 'right',
    render(record: EcProductData) {
      return h(TableAction as any, {
        style: 'button',
        actions: [
          {
            label: t('ecommerce.manageInventory'),
            onClick: handleOpenInventory.bind(null, record),
          },
          {
            label: t('common.edit'),
            onClick: handleEdit.bind(null, record),
          },
        ],
        dropDownActions: [
          {
            label: t('common.delete'),
            key: 'delete',
          },
        ],
        select: (key: string) => {
          if (key === 'delete') {
            dialog.warning({
              title: t('common.tip'),
              content: `${t('common.deleteConfirmPrefix')} ${record.title} ${t(
                'common.deleteConfirmSuffix'
              )}`,
              positiveText: t('common.positiveText'),
              negativeText: t('common.negativeText'),
              onPositiveClick: () => handleDelete(record),
            })
          }
        },
      })
    },
  })

  const loadDataTable = async (res: { current: number; size: number }) => {
    const resp = await ecommerceApi.searchProducts({ ...getFieldsValue() }, res)
    return resp.data
  }

  function reloadTable() {
    actionRef.value?.reload()
  }

  function handleSubmit() {
    reloadTable()
  }

  function handleReset() {
    reloadTable()
  }

  function handleCreate() {
    Object.assign(editForm, {
      uuid: '',
      spuCode: '',
      title: '',
      category: 'DIGITAL',
      brand: '',
      price: 99,
      originalPrice: 129,
      stock: 50,
      status: 'ON_SALE',
      support7dayReturn: true,
      warrantyMonths: 12,
      returnCondition: '保持原包装及配件完好',
      policyNotes: '支持7天无理由退换货',
      imageUrl: '',
      highlights: '',
    })
    showEditModal.value = true
  }

  function handleEdit(record: EcProductData) {
    Object.assign(editForm, {
      uuid: record.uuid,
      spuCode: record.spuCode || '',
      title: record.title || '',
      category: record.category || 'OTHER',
      brand: record.brand || '',
      price: Number(record.price ?? 0),
      originalPrice: Number(record.originalPrice ?? 0),
      stock: Number(record.stock ?? 0),
      status: record.status || 'ON_SALE',
      support7dayReturn:
        record.afterSalePolicy?.support_7day_return ?? record.support7dayReturn ?? true,
      warrantyMonths: record.afterSalePolicy?.warranty_months ?? record.warrantyMonths ?? 0,
      returnCondition: record.afterSalePolicy?.return_condition || '',
      policyNotes: record.afterSalePolicy?.notes || '',
      imageUrl: record.imageUrl || '',
      highlights: record.highlights || '',
    })
    showEditModal.value = true
  }

  function confirmSave(e: Event) {
    e.preventDefault()
    formRef.value?.validate(async (errors: any) => {
      if (errors) {
        window['$message'].error(t('common.fillCompleteInfo'))
        return
      }
      saving.value = true
      try {
        await ecommerceApi.saveProduct({
          uuid: editForm.uuid || undefined,
          spuCode: editForm.spuCode || undefined,
          title: editForm.title,
          category: editForm.category,
          brand: editForm.brand,
          price: editForm.price,
          originalPrice: editForm.originalPrice,
          stock: editForm.stock,
          status: editForm.status,
          imageUrl: editForm.imageUrl,
          highlights: editForm.highlights,
          afterSalePolicy: {
            support_7day_return: editForm.support7dayReturn,
            warranty_months: editForm.warrantyMonths,
            return_condition: editForm.returnCondition,
            notes: editForm.policyNotes,
          },
        })
        window['$message'].success(
          editForm.uuid ? t('common.editSuccess') : t('common.createSuccess')
        )
        showEditModal.value = false
        reloadTable()
      } finally {
        saving.value = false
      }
    })
  }

  async function handleOpenInventory(record: EcProductData) {
    const resp = await ecommerceApi.getProductDetail(record.uuid)
    const detail: EcProductData = resp.data
    inventoryProduct.value = detail
    inventoryForm.status = detail.status
    inventoryForm.skus = (detail.skus || []).map((sku) => ({
      skuUuid: sku.uuid,
      skuCode: sku.skuCode,
      skuName: sku.skuName,
      price: Number(sku.price ?? 0),
      stock: Number(sku.stock ?? 0),
      status: sku.status || 'ON_SALE',
    }))
    showInventoryModal.value = true
  }

  async function confirmInventorySave() {
    if (!inventoryProduct.value) {
      return
    }
    savingInventory.value = true
    try {
      await ecommerceApi.updateProductInventory(inventoryProduct.value.uuid, {
        status: inventoryForm.status,
        skus: inventoryForm.skus.map((s) => ({
          skuUuid: s.skuUuid,
          price: s.price,
          stock: s.stock,
          status: s.status,
        })),
      })
      window['$message'].success(t('common.updateSuccess'))
      showInventoryModal.value = false
      reloadTable()
    } finally {
      savingInventory.value = false
    }
  }

  async function handleDelete(record: EcProductData) {
    await ecommerceApi.deleteProduct(record.uuid)
    window['$message'].success(t('common.deleteSuccess'))
    reloadTable()
  }
</script>

<style lang="less" scoped></style>
