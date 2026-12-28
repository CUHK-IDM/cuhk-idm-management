// Templates are handled by the Vite resolver. Keep services, directives and
// named icons (including icon="..." and dynamic :is bindings) available globally.
import { ElMessage, ElNotification, ElLoading, ElInfiniteScroll } from 'element-plus'
import 'element-plus/es/components/message/style/css'
import 'element-plus/es/components/message-box/style/css'
import 'element-plus/es/components/notification/style/css'
import 'element-plus/es/components/loading/style/css'
import {
  ArrowDown, ArrowLeft, ArrowRight, ArrowUp, Avatar, Back, Bell,
  Box, Calendar, CaretBottom, CaretRight, ChatDotRound, ChatDotSquare, ChatLineRound,
  Check, CircleCheck, CircleClose, CircleCloseFilled, CirclePlusFilled, Clock, Close,
  Collection, Connection, CopyDocument, DataAnalysis, Delete, Document, DocumentCopy,
  Download, Edit, EditPen, Expand, Failed, Files, Filter,
  Finished, Flag, Fold, Folder, FolderAdd, FolderChecked, FolderOpened,
  FolderRemove, Grid, Key, Link, List, Loading, Lock,
  Management, Menu, Monitor, Moon, MoreFilled, Open, Paperclip,
  Plus, Promotion, QuestionFilled, Reading, Refresh, RefreshRight, Remove,
  RemoveFilled, Right, Search, Setting, Sort, SuccessFilled, Sunny,
  Switch, SwitchButton, Tickets, Timer, Top, TopRight, Upload,
  UploadFilled, User, UserFilled, VideoPlay, View, WarnTriangleFilled, Warning,
  WarningFilled, ZoomIn
} from '@element-plus/icons-vue'

const icons = [
  ArrowDown, ArrowLeft, ArrowRight, ArrowUp, Avatar, Back, Bell,
  Box, Calendar, CaretBottom, CaretRight, ChatDotRound, ChatDotSquare, ChatLineRound,
  Check, CircleCheck, CircleClose, CircleCloseFilled, CirclePlusFilled, Clock, Close,
  Collection, Connection, CopyDocument, DataAnalysis, Delete, Document, DocumentCopy,
  Download, Edit, EditPen, Expand, Failed, Files, Filter,
  Finished, Flag, Fold, Folder, FolderAdd, FolderChecked, FolderOpened,
  FolderRemove, Grid, Key, Link, List, Loading, Lock,
  Management, Menu, Monitor, Moon, MoreFilled, Open, Paperclip,
  Plus, Promotion, QuestionFilled, Reading, Refresh, RefreshRight, Remove,
  RemoveFilled, Right, Search, Setting, Sort, SuccessFilled, Sunny,
  Switch, SwitchButton, Tickets, Timer, Top, TopRight, Upload,
  UploadFilled, User, UserFilled, VideoPlay, View, WarnTriangleFilled, Warning,
  WarningFilled, ZoomIn
]

export const install = (app) => {
  app.use(ElMessage).use(ElNotification).use(ElLoading).use(ElInfiniteScroll)
  for (const icon of icons) app.component(icon.name, icon)
}
