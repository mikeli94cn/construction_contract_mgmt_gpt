<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { api, ApiError } from './api'

interface Summary {
  id: string
  reference: string
  title: string
  currency: string
  baseAmount: string
}

interface PartnerOption {
  id: string
  referenceCode: string
  legalName: string
}

interface Detail extends Summary {
  version: string
  revision: number
  partner: PartnerOption & { active: boolean }
  scopeSummary: string
  startDate: string | null
  endDate: string | null
  canEdit: boolean
}

const props = defineProps<{ projectId: string; disabled: boolean }>()
const emit = defineEmits<{ unauthorized: []; busyChange: [busy: boolean] }>()
const path = '/projects/' + props.projectId + '/contracts'
const optionsPath = '/projects/' + props.projectId + '/partner-options'
const items = ref<Summary[]>([])
const detail = ref<Detail | null>(null)
const page = ref(1)
const total = ref(0)
const size = 25
const canCreate = ref(false)
const busy = ref(false)
const error = ref('')
const editor = ref(false)
const editing = ref<Detail | null>(null)
const form = ref(fields(null))
const selectedPartner = ref<PartnerOption | null>(null)
const options = ref<PartnerOption[]>([])
const optionsLoading = ref(false)
const optionsError = ref('')
let optionRequest = 0
const partnerChoices = computed(() => {
  const pinned = selectedPartner.value
  return pinned && !options.value.some(item => item.id === pinned.id) ? [pinned, ...options.value] : options.value
})

function fields(draft: Detail | null) {
  return {
    reference: draft?.reference ?? '',
    title: draft?.title ?? '',
    partnerId: draft?.partner.id ?? '',
    scopeSummary: draft?.scopeSummary ?? '',
    currency: draft?.currency ?? '',
    baseAmount: draft?.baseAmount ?? '',
    startDate: draft?.startDate ?? '',
    endDate: draft?.endDate ?? '',
  }
}

async function run(action: () => Promise<void>) {
  if (busy.value || props.disabled) return
  busy.value = true
  error.value = ''
  emit('busyChange', true)
  try {
    await action()
  } catch (cause) {
    if (cause instanceof ApiError && cause.status === 401) emit('unauthorized')
    error.value = cause instanceof Error ? cause.message : 'The contract request failed'
  } finally {
    busy.value = false
    emit('busyChange', false)
  }
}

async function loadPage(next: number) {
  const result = await api<{ items: Summary[]; total: number; canCreate: boolean }>(
    path + '?' + new URLSearchParams({ page: String(next - 1), size: String(size) }))
  items.value = result.items
  total.value = result.total
  canCreate.value = result.canCreate
  page.value = next
}

function setPage(next: number) {
  return run(() => loadPage(next))
}

function open(id: string) {
  return run(async () => {
    detail.value = await api<Detail>(path + '/' + id)
  })
}

async function searchPartners(query: string) {
  const request = ++optionRequest
  optionsLoading.value = true
  optionsError.value = ''
  try {
    const result = await api<{ items: PartnerOption[] }>(
      optionsPath + '?' + new URLSearchParams({ q: query.trim().slice(0, 160) }))
    if (request === optionRequest) options.value = result.items
  } catch (cause) {
    if (request !== optionRequest) return
    if (cause instanceof ApiError && cause.status === 401) emit('unauthorized')
    options.value = []
    optionsError.value = cause instanceof Error ? cause.message : 'Could not load business partners'
  } finally {
    if (request === optionRequest) optionsLoading.value = false
  }
}

function selectPartner(id: string) {
  selectedPartner.value = partnerChoices.value.find(item => item.id === id) ?? null
}

function openEditor(draft: Detail | null) {
  if (busy.value || props.disabled) return
  editing.value = draft
  form.value = fields(draft)
  selectedPartner.value = draft?.partner ?? null
  options.value = []
  error.value = ''
  editor.value = true
  void searchPartners('')
}

function save() {
  return run(async () => {
    const original = editing.value
    const input = form.value
    detail.value = await api<Detail>(original ? path + '/' + original.id : path, {
      method: original ? 'PATCH' : 'POST',
      headers: original ? { 'If-Match': '"' + original.version + '"' } : undefined,
      body: JSON.stringify({
        ...input,
        reference: input.reference.trim(),
        currency: input.currency.trim().toUpperCase(),
        baseAmount: input.baseAmount.trim(),
        startDate: input.startDate || null,
        endDate: input.endDate || null,
      }),
    })
    editor.value = false
    await loadPage(page.value)
  })
}

function reloadDraft() {
  return run(async () => {
    if (!editing.value) return
    const latest = await api<Detail>(path + '/' + editing.value.id)
    detail.value = latest
    if (!latest.canEdit) {
      editor.value = false
      return
    }
    editing.value = latest
    form.value = fields(latest)
    selectedPartner.value = latest.partner
  })
}

function backToList() {
  detail.value = null
  setPage(page.value)
}

let initialized = false
watch(() => props.disabled, disabled => {
  if (!disabled && !initialized) {
    initialized = true
    void setPage(1)
  }
}, { immediate: true })
</script>

<template>
  <section class="draft-contracts" aria-labelledby="draft-contracts-heading" v-loading="busy">
    <el-alert v-if="error && !editor" :title="error" type="error" show-icon @close="error = ''" />
    <template v-if="detail">
      <el-button link type="primary" :disabled="busy || disabled" @click="backToList">Back to contracts</el-button>
      <div class="section-heading">
        <div>
          <h3 id="draft-contracts-heading">{{ detail.title }}</h3>
          <p class="muted contract-meta">{{ detail.reference }} · Draft · Revision {{ detail.revision }}</p>
        </div>
        <el-button v-if="detail.canEdit" type="primary" :disabled="busy || disabled" @click="openEditor(detail)">
          Edit draft
        </el-button>
      </div>
      <dl class="contract-details">
        <div><dt>Business partner</dt><dd>{{ detail.partner.legalName }} ({{ detail.partner.referenceCode }}){{ detail.partner.active ? '' : ' · Inactive' }}</dd></div>
        <div><dt>Base amount</dt><dd>{{ detail.currency }} {{ detail.baseAmount }}</dd></div>
        <div v-if="detail.startDate"><dt>Start date</dt><dd>{{ detail.startDate }}</dd></div>
        <div v-if="detail.endDate"><dt>End date</dt><dd>{{ detail.endDate }}</dd></div>
        <div class="contract-scope"><dt>Scope summary</dt><dd>{{ detail.scopeSummary }}</dd></div>
      </dl>
    </template>
    <template v-else>
      <div class="section-heading">
        <h3 id="draft-contracts-heading">Contracts</h3>
        <el-button v-if="canCreate" type="primary" :disabled="busy || disabled" @click="openEditor(null)">New draft</el-button>
      </div>
      <el-table row-key="id" :data="items" empty-text="No drafts to display">
        <el-table-column label="Contract" min-width="200">
          <template #default="{ row }">
            <el-button link type="primary" :disabled="busy || disabled" @click="open(row.id)">{{ row.title }}</el-button>
          </template>
        </el-table-column>
        <el-table-column label="Reference" prop="reference" min-width="120" />
        <el-table-column label="Base amount" min-width="140">
          <template #default="{ row }">{{ row.currency }} {{ row.baseAmount }}</template>
        </el-table-column>
        <el-table-column label="Status" width="90">Draft</el-table-column>
      </el-table>
      <el-pagination v-if="total > size" layout="prev, pager, next" :current-page="page" :page-size="size"
        :total="total" :disabled="busy || disabled" @current-change="setPage" />
    </template>
    <el-dialog v-model="editor" :title="editing ? 'Edit draft contract' : 'New draft contract'" width="min(94vw, 580px)"
      :close-on-click-modal="!busy" :close-on-press-escape="!busy" :show-close="!busy" @close="error = ''">
      <el-alert v-if="error" :title="error" type="error" show-icon :closable="false" />
      <el-form label-position="top" :disabled="busy || disabled" @submit.prevent="save">
        <el-form-item label="Reference" for="contract-reference">
          <el-input id="contract-reference" v-model="form.reference" maxlength="40" required />
        </el-form-item>
        <el-form-item label="Title" for="contract-title">
          <el-input id="contract-title" v-model="form.title" maxlength="160" required />
        </el-form-item>
        <el-form-item label="Business partner" for="contract-partner" :error="optionsError">
          <el-select id="contract-partner" v-model="form.partnerId" filterable remote
            placeholder="Search active partners" :remote-method="searchPartners" :loading="optionsLoading"
            @change="selectPartner">
            <el-option v-for="partner in partnerChoices" :key="partner.id" :value="partner.id"
              :label="partner.referenceCode + ' · ' + partner.legalName" />
          </el-select>
        </el-form-item>
        <el-form-item label="Scope summary" for="contract-scope">
          <el-input id="contract-scope" v-model="form.scopeSummary" type="textarea" :rows="3" maxlength="4000" required />
        </el-form-item>
        <div class="contract-fields">
          <el-form-item label="Currency code" for="contract-currency">
            <el-input id="contract-currency" v-model="form.currency" placeholder="USD" maxlength="3" required />
          </el-form-item>
          <el-form-item label="Base amount" for="contract-base">
            <el-input id="contract-base" v-model="form.baseAmount" inputmode="decimal" maxlength="20" required />
          </el-form-item>
          <el-form-item label="Start date" for="contract-start">
            <el-input id="contract-start" v-model="form.startDate" type="date" />
          </el-form-item>
          <el-form-item label="End date" for="contract-end">
            <el-input id="contract-end" v-model="form.endDate" type="date" />
          </el-form-item>
        </div>
        <el-button type="primary" native-type="submit" :loading="busy" :disabled="!form.partnerId">
          {{ editing ? 'Save changes' : 'Create draft' }}
        </el-button>
        <el-button v-if="editing && error" @click="reloadDraft">Reload saved draft</el-button>
      </el-form>
    </el-dialog>
  </section>
</template>

<style scoped>
.draft-contracts { border-top: 1px solid #dbe3e7; margin-top: 1.5rem; padding-top: 1.25rem; }
h3 { margin: 0; font-size: 1.25rem; overflow-wrap: anywhere; }
.contract-meta { margin: .25rem 0 0; }
.contract-details, .contract-fields { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: .65rem 1rem; }
.contract-details dt { font-weight: 600; }
.contract-details dd { margin: .25rem 0 0; overflow-wrap: anywhere; white-space: pre-wrap; }
.contract-scope { grid-column: 1 / -1; }
@media (max-width: 480px) {
  .contract-fields { grid-template-columns: 1fr; }
}
</style>
