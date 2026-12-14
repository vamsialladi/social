package com.truehunt.social.controller;

import com.truehunt.social.dto.ApiResponse;
import com.truehunt.social.dto.JobApplicationRequest;
import com.truehunt.social.dto.JobDto;
import com.truehunt.social.security.AuthenticatedUserResolver;
import com.truehunt.social.service.JobService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/jobs")
public class JobController {

    private final JobService jobService;
    private final AuthenticatedUserResolver authenticatedUserResolver;

    public JobController(JobService jobService) {
        this(jobService, null);
    }

    @Autowired
    public JobController(JobService jobService, @Autowired(required = false) AuthenticatedUserResolver authenticatedUserResolver) {
        this.jobService = jobService;
        this.authenticatedUserResolver = authenticatedUserResolver;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<List<JobDto>>> getAllJobs(
            @RequestParam(required = false) Map<String, String> params,
            HttpServletRequest request
    ) {
        String caller = authenticatedUserResolver != null ? authenticatedUserResolver.resolveEmail(request) : null;
        List<JobDto> list = jobService.getAll(params, caller);
        return ResponseEntity.ok(ApiResponse.success(list));
    }

    @GetMapping("/{id}")
    public ResponseEntity<ApiResponse<JobDto>> getJobById(@PathVariable String id, HttpServletRequest request) {
        String caller = authenticatedUserResolver != null ? authenticatedUserResolver.resolveEmail(request) : null;
        JobDto job = jobService.getById(id, caller);
        return ResponseEntity.ok(ApiResponse.success(job));
    }

    @PostMapping("/{jobId}/applications")
    public ResponseEntity<ApiResponse<Map<String, Object>>> applyToJob(
            @PathVariable String jobId,
            @Valid @RequestBody JobApplicationRequest application
    ) {
        Map<String, Object> res = jobService.apply(jobId, application);
        return ResponseEntity.ok(ApiResponse.success(res));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<JobDto>> createJob(@RequestBody JobDto job) {
        JobDto created = jobService.createJob(job);
        return ResponseEntity.ok(ApiResponse.success(created));
    }
}
