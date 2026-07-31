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
  min?: number;
  options?: SelectOption[];
  optionsApiPath?: string;
  optionLabelFields?: string[];
  readonly?: boolean;
  editMaskFrom?: string;
}

export interface CrudColumn {
  prop: string;
  label: string;
  width?: number | string;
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
  defaultsApiPath?: string;
  operationWidth?: number;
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
