use nn::*;
use tract_onnx::prelude::*;
fn main() {
    main_loop("tract", |path| {
        let mut m = tract_onnx::onnx().model_for_path(path).unwrap();
        let ids: Vec<String> = m.input_outlets().unwrap().iter().map(|o| m.node(o.node).name.clone()).collect();
        let n = |m: &InferenceModel, s: &str| m.symbols.sym(s);
        for (k, id) in ids.iter().enumerate() {
            let (l, u, kk, nn_, p, b) = (n(&m, "L"), n(&m, "u"), n(&m, "k"), n(&m, "n"), n(&m, "P"), n(&m, "B"));
            let f = match id.as_str() {
                "mask" => InferenceFact::dt_shape(bool::datum_type(), tvec![1.to_dim(), 1.to_dim(), l.to_dim(), l.to_dim()]),
                "proj_pos" => InferenceFact::dt_shape(i64::datum_type(), tvec![u.to_dim()]),
                "target_node" | "target_ids" => InferenceFact::dt_shape(i64::datum_type(), tvec![kk.to_dim(), nn_.to_dim()]),
                "pre" => InferenceFact::dt_shape(i64::datum_type(), tvec![1.to_dim(), p.to_dim()]),
                "cand" => InferenceFact::dt_shape(i64::datum_type(), tvec![b.to_dim(), nn_.to_dim()]),
                _ => InferenceFact::dt_shape(i64::datum_type(), tvec![1.to_dim(), l.to_dim()]),
            };
            m.set_input_fact(k, f).unwrap();
        }
        let plan = m.into_optimized().unwrap().into_runnable().unwrap();
        Box::new(move |input: &Input| {
            let inputs: TVec<TValue> = ids.iter().map(|id| {
                let t = get(input, id);
                let v: Tensor2 = match &t.data {
                    Data::I64(v) => tract_onnx::prelude::Tensor::from_shape(&t.dims, v).unwrap(),
                    Data::U8(v) => tract_onnx::prelude::Tensor::from_shape(&t.dims, &v.iter().map(|&x| x != 0).collect::<Vec<bool>>()).unwrap(),
                };
                v.into()
            }).collect();
            let r = plan.run(inputs).unwrap();
            r[0].to_plain_array_view::<f32>().unwrap().iter().copied().collect()
        })
    });
}
type Tensor2 = tract_onnx::prelude::Tensor;
