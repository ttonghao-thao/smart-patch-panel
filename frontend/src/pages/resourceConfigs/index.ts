import type { ResourceConfigMap } from './shared';
import { basicDataResourceConfigs } from './basicData';
import { baseResourceConfigs } from './base';
import { phase2ResourceConfigs } from './phase2';
import { phase3ResourceConfigs } from './phase3';

export const resourceConfigs: ResourceConfigMap = {
  ...baseResourceConfigs,
  ...basicDataResourceConfigs,
  ...phase2ResourceConfigs,
  ...phase3ResourceConfigs
};
