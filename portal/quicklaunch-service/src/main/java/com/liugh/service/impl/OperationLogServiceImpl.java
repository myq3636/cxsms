package com.liugh.service.impl;

import com.liugh.entity.OperationLog;
import com.liugh.mapper.OperationLogMapper;
import com.liugh.service.IOperationLogService;
import com.baomidou.mybatisplus.service.impl.ServiceImpl;
import org.springframework.stereotype.Service;

/**
 * <p>
 * 操作日志表 服务实现类
 * </p>
 *
 * @author liugh123
 * @since 2018-12-26
 */
@Service
public class OperationLogServiceImpl extends ServiceImpl<OperationLogMapper, OperationLog> implements IOperationLogService {

}
