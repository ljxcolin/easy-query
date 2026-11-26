import request from './request';
import type { ConnectionTestResult, DataSource, Response } from '../types';

export default {
  // 获取所有数据源
  getAllDataSources(): Promise<Response<DataSource[]>> {
    return request.get('/data-sources');
  },
  // 获取单个数据源 (按名称)
  getDataSourceByName(name: string): Promise<Response<DataSource>> {
    return request.get(`/data-sources/name/${name}`);
  },
  // 获取单个数据源 (按 ID)
  getDataSourceById(id: number): Promise<Response<DataSource>> {
    return request.get(`/data-sources/${id}`);
  },
  // 创建数据源
  createDataSource(dataSource: DataSource): Promise<Response<DataSource>> {
    return request.post('/data-sources', dataSource);
  },
  // 更新数据源 (按 ID)
  updateDataSourceById(id: number, dataSource: DataSource): Promise<Response<DataSource>> {
    return request.put(`/data-sources/${id}`, dataSource);
  },
  // 删除数据源 (按 ID)
  deleteDataSourceById(id: number): Promise<Response<void>> {
    return request.delete(`/data-sources/${id}`);
  },
  // 用表单配置测试连接（数据源可能尚未保存；编辑场景传 id，密码留空则用库中密码）
  testConnectionByConfig(payload: DataSource): Promise<Response<ConnectionTestResult>> {
    return request.post('/data-sources/test-connection', payload);
  },
  // 检测已保存数据源的连接（刷新并返回最新连接状态）
  testConnection(id: number): Promise<Response<DataSource>> {
    return request.post(`/data-sources/${id}/test-connection`);
  },
  // 获取数据源下的所有表
  getTables(dataSourceId: number): Promise<Response<string[]>> {
    return request.get(`/data-sources/${dataSourceId}/tables`);
  }
};
