{
  "targets": [
    {
      "target_name": "edu_memory",
      "sources": ["src/memory.c"],
      "defines": ["NAPI_VERSION=8"],
      "conditions": [
        ["OS=='mac'", { "libraries": [] }],
        ["OS=='win'", { "libraries": ["psapi.lib"] }],
        ["OS=='linux'", { "libraries": [] }]
      ],
      "cflags": ["-O2", "-fvisibility=hidden"],
      "cflags_cc": ["-O2", "-fvisibility=hidden"],
      "xcode_settings": {
        "GCC_OPTIMIZATION_LEVEL": "2",
        "GCC_SYMBOLS_PRIVATE_EXTERN": "YES"
      },
      "msvs_settings": {
        "VCCLCompilerTool": { "Optimization": 2 }
      }
    }
  ]
}
