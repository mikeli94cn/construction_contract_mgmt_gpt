<script setup lang="ts">
import { onMounted, ref } from 'vue'
import { api, ApiError } from './api'

type Status = 'ACTIVE' | 'INACTIVE'

interface Partner {
  id: string
  referenceCode: string
  legalName: string
  registrationIdentifier: string | null
  contactEmail: string | null
  status: Status
  version: string
}

const props = defineProps<{ disabled: boolean }>()
const emit = defineEmits<{ unauthorized: []; busyChange: [busy: boolean] }>()
const partners = ref<Partner[]>([])
const query = ref('')
const statusFilter = ref<Status | ''>('')
const search = ref({ query: '', status: '' })
const page = ref(1)
const size = 25
const total = ref(0)
const busy = ref(false)
const error = ref('')
const editorError = ref('')
const editor = ref(false)
const editing = ref<Partner | null>(null)
const form = ref(fields(null))

function fields(partner: Partner | null) {
  const status: Status = partner?.status ?? 'ACTIVE'
  return {
    referenceCode: partner?.referenceCode ?? '',
    legalName: partner?.legalName ?? '',
    registrationIdentifier: partner?.registrationIdentifier ?? '',
    contactEmail: partner?.contactEmail ?? '',
    status,
  }
}

async function run(action: () => Promise<void>, message = error) {
  if (busy.value || props.disabled) return
  busy.value = true
  emit('busyChange', true)
  message.value = ''
  try {
    await action()
  } catch (cause) {
    if (cause instanceof ApiError && cause.status === 401) emit('unauthorized')
    message.value = cause instanceof Error ? cause.message : 'The request could not be completed'
  } finally {
    busy.value = false
    emit('busyChange', false)
  }
}

async function load(next: number, filters = search.value) {
  const params = new URLSearchParams({ q: filters.query, page: String(next - 1), size: String(size) })
  if (filters.status) params.set('status', filters.status)
  const result = await api<{ items: Partner[]; total: number }>('/partners?' + params)
  partners.value = result.items
  total.value = result.total
  page.value = next
  search.value = filters
}

function applySearch() {
  return run(() => load(1, { query: query.value.trim(), status: statusFilter.value }))
}

function setPage(next: number) {
  return run(() => load(next))
}

function openEditor(partner: Partner | null) {
  editing.value = partner
  form.value = fields(partner)
  editorError.value = ''
  editor.value = true
}

function reloadPartner() {
  return run(async () => {
    if (editing.value) openEditor(await api<Partner>('/partners/' + editing.value.id))
  }, editorError)
}

function save() {
  return run(async () => {
    const partner = editing.value
    const { status, ...details } = form.value
    await api(partner ? '/partners/' + partner.id : '/partners', {
      method: partner ? 'PATCH' : 'POST',
      headers: partner ? { 'If-Match': '"' + partner.version + '"' } : undefined,
      body: JSON.stringify(partner ? { ...details, status } : details),
    })
    editor.value = false
    error.value = ''
    try {
      await load(1)
    } catch (cause) {
      if (cause instanceof ApiError && cause.status === 401) emit('unauthorized')
      error.value = 'Partner saved. Could not refresh the registry. Search again to reload it.'
    }
  }, editorError)
}

onMounted(() => run(() => load(1)))
</script>

<template>
  <section class="panel">
    <div class="section-heading">
      <h2>Business partners</h2>
      <el-button type="primary" :disabled="busy" @click="openEditor(null)">Add partner</el-button>
    </div>
    <form class="partner-search" @submit.prevent="applySearch">
      <el-input v-model="query" aria-label="Search partners" placeholder="Reference or legal name"
        maxlength="160" clearable :disabled="busy" />
      <el-select v-model="statusFilter" aria-label="Partner status filter" placeholder="All statuses" :disabled="busy">
        <el-option label="All statuses" value="" />
        <el-option label="Active" value="ACTIVE" />
        <el-option label="Inactive" value="INACTIVE" />
      </el-select>
      <el-button native-type="submit" :disabled="busy">Search</el-button>
    </form>
    <el-alert v-if="error" :title="error" type="error" show-icon @close="error = ''" />
    <el-table :data="partners" v-loading="busy" row-key="id" empty-text="No partners found">
      <el-table-column label="Reference" prop="referenceCode" min-width="120" />
      <el-table-column label="Legal name" prop="legalName" min-width="190" />
      <el-table-column label="Status" min-width="100">
        <template #default="{ row }">{{ row.status === 'ACTIVE' ? 'Active' : 'Inactive' }}</template>
      </el-table-column>
      <el-table-column label="Actions" width="90">
        <template #default="{ row }">
          <el-button link type="primary" :disabled="busy" :aria-label="'Edit ' + row.legalName"
            @click="openEditor(row)">Edit</el-button>
        </template>
      </el-table-column>
    </el-table>
    <el-pagination v-if="total > size" layout="prev, pager, next" :current-page="page" :page-size="size"
      :total="total" :disabled="busy" @current-change="setPage" />

    <el-dialog v-model="editor" :title="editing ? 'Edit partner' : 'Add partner'" width="min(92vw, 460px)"
      :close-on-click-modal="!busy" :close-on-press-escape="!busy" :show-close="!busy">
      <el-alert v-if="editorError" :title="editorError" type="error" show-icon :closable="false" />
      <el-form label-position="top" :disabled="busy" @submit.prevent="save">
        <el-form-item label="Reference code" for="partner-reference">
          <el-input id="partner-reference" v-model="form.referenceCode" required maxlength="40"
            pattern="[A-Za-z0-9_\-]{1,40}" />
        </el-form-item>
        <el-form-item label="Legal name" for="partner-name">
          <el-input id="partner-name" v-model="form.legalName" required maxlength="160" />
        </el-form-item>
        <el-form-item label="Registration identifier" for="partner-registration">
          <el-input id="partner-registration" v-model="form.registrationIdentifier" maxlength="80" />
        </el-form-item>
        <el-form-item label="Contact email" for="partner-email">
          <el-input id="partner-email" v-model="form.contactEmail" type="email" maxlength="254" />
        </el-form-item>
        <el-form-item v-if="editing" label="Status" for="partner-status">
          <el-select id="partner-status" v-model="form.status">
            <el-option label="Active" value="ACTIVE" />
            <el-option label="Inactive" value="INACTIVE" />
          </el-select>
        </el-form-item>
        <el-button type="primary" native-type="submit" :loading="busy">{{ editing ? 'Save changes' : 'Add partner' }}</el-button>
        <el-button v-if="editing && editorError" @click="reloadPartner">Reload saved details</el-button>
      </el-form>
    </el-dialog>
  </section>
</template>

<style scoped>
.partner-search { display: flex; flex-wrap: wrap; gap: .5rem; margin-bottom: 1rem; }
.partner-search .el-input { flex: 1 1 14rem; }
.partner-search .el-select { width: 10rem; }
</style>
