export type FieldType = 'text' | 'password' | 'number' | 'textarea' | 'select' | 'switch';

export interface SelectOption {
  label: string;
  value: string | number | boolean;
}

export interface CrudField {
  prop: string;
  label: string;
  type?: FieldType;
  required?: boolean;
  placeholder?: string;
  hint?: string;
  sectionTitle?: string;
  min?: number;
  options?: SelectOption[];
  multipleCsv?: boolean;
  optionsApiPath?: string;
  optionLabelFields?: string[];
  readonly?: boolean;
  /** 编辑既有记录时只读，新增时可编辑（例如 MQTT 客户端 ID 新增可录入、编辑不可改） */
  readonlyOnEdit?: boolean;
  editMaskFrom?: string;
}

export interface CrudColumn {
  prop: string;
  label: string;
  width?: number | string;
  minWidth?: number | string;
  align?: 'left' | 'center' | 'right';
  type?: 'boolean' | 'datetime';
  options?: SelectOption[];
  lookupApiPath?: string;
  lookupLabelFields?: string[];
}

export interface CrudConfig {
  title: string;
  apiPath: string;
  columns: CrudColumn[];
  fields: CrudField[];
  defaults?: Record<string, unknown>;
  description?: string;
  writeRoles?: string[];
  readOnly?: boolean;
  defaultsApiPath?: string;
  operationWidth?: number;
  operationItemsEqual?: boolean;
}

export interface PageResponse<T> {
  records: T[];
  total: number;
  size: number;
  current: number;
}

export interface EntityRecord {
  id?: number;
  [key: string]: unknown;
}
