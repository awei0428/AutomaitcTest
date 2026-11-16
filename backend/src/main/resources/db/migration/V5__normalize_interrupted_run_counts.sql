UPDATE test_run r
SET passed_count = (SELECT COUNT(*) FROM test_step_result s WHERE s.run_id = r.id AND s.status = 'PASSED'),
    failed_count = (SELECT COUNT(*) FROM test_step_result s WHERE s.run_id = r.id AND s.status = 'FAILED')
WHERE r.failure_reason = '服务重启，任务已中断';
