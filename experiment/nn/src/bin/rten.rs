use nn::*;
use rten::{ModelOptions, RunOptions, ThreadPool, Value, ValueOrView};
use rten_tensor::prelude::*;
use rten_tensor::Tensor as RT;
use std::sync::Arc;
fn main() {
    main_loop("rten", |path| {
        let mut o = ModelOptions::with_all_ops();
        if std::env::var("PREPACK").is_ok() { o.prepack_weights(true); }
        let model = o.load_file(path).unwrap();
        let options = RunOptions::default().with_thread_pool(Some(Arc::new(ThreadPool::with_num_threads(1))));
        let out = model.output_ids()[0];
        Box::new(move |input: &Input| {
            let inputs: Vec<_> = input.iter().map(|t| {
                let v: Vec<i32> = match &t.data { Data::I64(v) => v.iter().map(|&x| x as i32).collect(), Data::U8(v) => v.iter().map(|&x| x as i32).collect() };
                (model.node_id(&t.name).unwrap(), ValueOrView::from(Value::from(RT::from_data(&t.dims, v))))
            }).collect();
            let [r] = model.run_n(inputs, [out], Some(options.clone())).unwrap();
            let r: RT<f32> = r.try_into().unwrap();
            r.to_vec()
        })
    });
}
