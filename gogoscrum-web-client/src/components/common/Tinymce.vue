<template>
  <div class="tinymce-box">
    <editor v-model="myModelValue" licenseKey="gpl" :init="init" :disabled="disabled"> </editor>
  </div>
</template>
<script setup>
import Editor from '@tinymce/tinymce-vue'
import tinymce from 'tinymce/tinymce'
import uploader from '@/utils/uploader.js'
import { computed, nextTick, onMounted, reactive } from 'vue'

onMounted(() => {
  nextTick(() => {
    tinymce.init({})
  })
})

const emit = defineEmits(['update:modelValue'])
const props = defineProps({
  modelValue: {
    type: String,
    default: ''
  },
  disabled: {
    type: Boolean,
    default: false
  },
  plugins: {
    type: [String, Array],
    default: 'lists image table wordcount link code preview'
  },
  toolbar: {
    type: [String, Array],
    default:
      'undo redo |  blocks | bold italic forecolor backcolor | alignleft aligncenter alignright alignjustify | bullist numlist outdent indent | lists image table | link | code preview'
  },
  height: {
    type: Number,
    default: 400
  },
  menubar: {
    type: [Boolean, String],
    default: 'edit insert view format table tools help'
  },
  branding: {
    type: Boolean,
    default: false
  },
  dark: {
    type: Boolean,
    default: false
  },
  // 只录入文字：保留字号、加粗、颜色、列表、对齐等格式，不允许插入或粘贴图片、表格、媒体（附件另行上传）。
  textOnly: {
    type: Boolean,
    default: false
  }
})

const { height, plugins, toolbar, branding, menubar, dark, textOnly } = props
const TEXT_TOOLBAR =
  'fontsize | bold italic underline | forecolor backcolor | bullist numlist | alignleft aligncenter | removeformat'
const init = reactive({
  relative_urls: false,
  highlight_on_focus: false,
  image_dimensions: false,
  image_description: false,
  image_class_list: [{ title: 'Auto', value: 'img-fluid' }],
  content_style: '.img-fluid{ max-width: 100%;  height: auto;  object-fit: cover;}',
  base_url: import.meta.env.VITE_TINY_MCE_BASE_URL,
  suffix: '.min',
  language: localStorage['locale'] == 'en' ? 'en' : 'zh_CN',
  height: height,
  plugins: plugins,
  toolbar: toolbar,
  branding: branding,
  menubar: menubar,
  images_upload_handler: uploader.uploadFromTinymce,
  paste_data_images: true,
  skin: dark ? 'oxide-dark' : 'oxide',
  content_css: dark ? 'dark' : 'default',
  ...(textOnly
    ? {
        plugins: 'lists',
        toolbar: TEXT_TOOLBAR,
        // 一行紧凑工具栏（约 600px 即可全部显示），窄屏时换行而不是把按钮藏进「更多」；
        // 不显示菜单栏和底部路径栏，把空间留给正文。撤销/重做用 Ctrl+Z / Ctrl+Y。
        toolbar_mode: 'wrap',
        menubar: false,
        statusbar: false,
        font_size_formats: '12px 14px 16px 18px 20px',
        paste_data_images: false,
        images_upload_handler: undefined,
        invalid_elements: 'img,picture,svg,video,audio,source,iframe,object,embed,table,thead,tbody,tfoot,tr,th,td,caption,colgroup,col',
        content_style: 'body{font-size:14px;line-height:1.7;margin:10px 12px} p{margin:0 0 6px}'
      }
    : {})
})

const myModelValue = computed({
  get() {
    return props.modelValue
  },
  set(value) {
    emit('update:modelValue', value)
  }
})
</script>
