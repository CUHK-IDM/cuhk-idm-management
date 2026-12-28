// Templates are handled by the Vite resolver. Keep services, directives and
// named icons (including icon="..." and dynamic :is bindings) available globally.
import { ElMessage, ElNotification, ElLoading } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/es/components/notification/style/css'
import 'element-plus/es/components/loading/style/css'
import {
  Avatar, CaretBottom, ChatDotSquare, ChatLineRound, CirclePlusFilled, Clock, Connection,
  CopyDocument, Delete, Document, Download, Failed, Files, Filter,
  FolderOpened, Key, Loading, Lock, Menu, Moon, MoreFilled,
  Paperclip, Refresh, RefreshLeft, Right, Search, Setting, Sunny,
  SwitchButton, Unlock, Upload, User, UserFilled, WarningFilled, ZoomIn
} from '@element-plus/icons-vue'

const icons = [
  Avatar, CaretBottom, ChatDotSquare, ChatLineRound, CirclePlusFilled, Clock, Connection,
  CopyDocument, Delete, Document, Download, Failed, Files, Filter,
  FolderOpened, Key, Loading, Lock, Menu, Moon, MoreFilled,
  Paperclip, Refresh, RefreshLeft, Right, Search, Setting, Sunny,
  SwitchButton, Unlock, Upload, User, UserFilled, WarningFilled, ZoomIn
]

export const install = (app) => {
  app.use(ElMessage).use(ElNotification).use(ElLoading)
  for (const icon of icons) app.component(icon.name, icon)
}
