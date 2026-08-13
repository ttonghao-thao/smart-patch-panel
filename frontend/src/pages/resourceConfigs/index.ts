import type { ResourceConfigMap } from './shared';
import { baseResourceConfigs } from './base';
import { phase2ResourceConfigs } from './phase2';
import { phase3ResourceConfigs } from './phase3';

export const resourceConfigs: ResourceConfigMap = {
  ...baseResourceConfigs,
  ...phase2ResourceConfigs,
  ...phase3ResourceConfigs
};
